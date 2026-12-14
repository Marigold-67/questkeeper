"""Run the model checks and isolated Minecraft probes using locally cached Minecraft and NeoForge."""

import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import uuid
import zipfile

PROJECT = Path(__file__).resolve().parents[1]
TEST_PLAYER = "b0894f5988084f23b6bca154d0c74ed1"
sys.path.insert(0, str(PROJECT / "tools"))
from build_offline import OUTPUT, VERSION, compile_classpath, launcher_libraries, write_args


def version(install, name):
    return json.loads((install / "versions" / name / f"{name}.json").read_text(encoding="utf-8"))


def seed_capacity(world):
    user = str(uuid.UUID(TEST_PLAYER))
    quests = []
    for kind in ("PERSONAL", "ASSIGNED", "GLOBAL"):
        for index in range(100):
            quests.append({
                "id": str(uuid.uuid5(uuid.NAMESPACE_OID, kind + str(index))),
                "kind": kind,
                "text": {"title": f"{index:02} " + "\u6c34" * 97, "description": "\U0001f98a" * 500},
                "createdBy": user if kind == "PERSONAL" else "Fixture",
                "recipient": None if kind == "GLOBAL" else user,
                "createdAt": 1,
                "updatedAt": 1,
            })
    output = world / "data" / "questkeeper.json"
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("x", encoding="utf-8") as file:
        json.dump({"format": 1, "quests": quests, "progress": []}, file, ensure_ascii=False)


class Checks:
    def __init__(self, install, java_home, directory, jar=None, neo_version="21.1.250"):
        self.install = install
        self.java = java_home / "bin" / ("java.exe" if os.name == "nt" else "java")
        self.javac = java_home / "bin" / ("javac.exe" if os.name == "nt" else "javac")
        self.root = directory
        directory.mkdir(parents=True, exist_ok=True)
        artifact = jar or PROJECT / "build" / "libs" / OUTPUT
        self.jar = directory / artifact.name
        shutil.copy2(artifact, self.jar)
        self.version = f"neoforge-{neo_version}"
        self.neo = version(install, self.version)
        self.libraries = launcher_libraries(install, self.version)
        self.classpath = [self.jar, *compile_classpath(install, self.version)]

    def compile(self, source, out):
        out.mkdir(parents=True, exist_ok=True)
        argfile = out / "compile.args"
        write_args(argfile, [
            "--release", "21", "-encoding", "UTF-8", "-proc:none", "-d", out, "-cp",
            os.pathsep.join(map(str, self.classpath)), *source,
        ])
        subprocess.run([str(self.javac), "@" + str(argfile)], check=True)

    def model(self):
        with tempfile.TemporaryDirectory(dir=self.root) as tmp:
            path = Path(tmp)
            self.compile([PROJECT / "checks" / "QuestStoreCheck.java"], path)
            subprocess.run([str(self.java), "-cp", os.pathsep.join(map(str, [path, *self.classpath])),
                            "dev.solmara.questkeeper.server.QuestStoreCheck", str(path / "world")], check=True)

    def storage_audit(self, reproduce=False, soak_minutes=0, benchmark=False):
        with tempfile.TemporaryDirectory(dir=self.root) as tmp:
            path = Path(tmp)
            self.compile([PROJECT / "checks" / "QuestStorageAudit.java"], path)
            subprocess.run([str(self.java), "-cp", os.pathsep.join(map(str, [path, *self.classpath])),
                            "dev.solmara.questkeeper.server.QuestStorageAudit", str(path / "world"),
                            *(["repro"] if reproduce else ["soak", str(soak_minutes)] if soak_minutes
                              else ["benchmark"] if benchmark else [])],
                           check=True)

    def hud_preferences(self):
        with tempfile.TemporaryDirectory(dir=self.root) as tmp:
            path = Path(tmp)
            self.compile([PROJECT / "checks" / "HudPreferencesAudit.java"], path)
            subprocess.run([str(self.java), "-cp", os.pathsep.join(map(str, [path, *self.classpath])),
                            "dev.solmara.questkeeper.client.HudPreferencesAudit", str(path / "instance")], check=True)

    def fixture(self, run):
        probe = PROJECT / "checks" / "probe"
        sources = list((probe / "src").rglob("*.java"))
        directory = run / "mods"
        directory.mkdir(parents=True, exist_ok=True)
        shutil.copy2(self.jar, directory)
        with tempfile.TemporaryDirectory(dir=self.root) as tmp:
            out = Path(tmp)
            self.compile(sources, out)
            with zipfile.ZipFile(directory / "questkeeper-probe.jar", "w", zipfile.ZIP_DEFLATED) as archive:
                for root, glob in ((out, "*.class"), (probe / "resources", "*")):
                    for path in root.rglob(glob):
                        if path.is_file():
                            archive.write(path, path.relative_to(root).as_posix())

    def jvm(self, libraries):
        values = {
            "${library_directory}": libraries.as_posix(),
            "${version_name}": self.version,
            "${classpath_separator}": os.pathsep,
        }
        jvm = []
        for arg in self.neo["arguments"]["jvm"]:
            if isinstance(arg, str) and arg != "-cp":
                for name, value in values.items():
                    arg = arg.replace(name, value)
                jvm.append(arg)
        return jvm, set(jvm[jvm.index("-p") + 1].split(os.pathsep))

    def launch(self, run, tag, args, marker, timeout=160):
        argfile = run / f"{tag}.args"
        log = self.root / f"{tag}.log"
        write_args(argfile, args)
        with log.open("wb") as file:
            process = subprocess.run([str(self.java), "@" + str(argfile)], cwd=run,
                                     stdout=file, stderr=subprocess.STDOUT, timeout=timeout,
                                     creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
        output = log.read_text(encoding="utf-8", errors="replace")
        print(f"{tag}: exit {process.returncode}, log {log}")
        for line in output.splitlines():
            if line.startswith(("PASS ", "REPRO ")) or "]: PASS " in line or "QUESTKEEPER_" in line or "Done (" in line:
                print(line)
        if process.returncode != 0 or marker not in output:
            print("\n".join(output.splitlines()[-45:]))
            raise SystemExit(1)

    def server(self, cache, no_tcp, corrupt=False, soak_seconds=0):
        run = self.root / "server"
        self.fixture(run)
        libs = cache.resolve()
        jvm, modules = self.jvm(libs)
        cp = []
        for jar in self.libraries.values():
            if jar.is_file() and "natives-" not in jar.name:
                cached = libs / jar.relative_to(self.install / "libraries")
                if cached.is_file() and cached.as_posix() not in modules:
                    cp.append(cached.as_posix())
        (run / "eula.txt").write_text("eula=true\n", encoding="utf-8")
        (run / "server.properties").write_text(
            "server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nenforce-secure-profile=false\n"
            "level-type=minecraft:flat\nspawn-protection=0\nview-distance=3\nsimulation-distance=3\n",
            encoding="utf-8",
        )
        damaged = run / "world" / "data" / "questkeeper.json"
        invalid_save = b'{"format":1,"quests":[null],"quests":[],"progress":[]}'
        if corrupt:
            damaged.parent.mkdir(parents=True, exist_ok=True)
            damaged.write_bytes(invalid_save)
        for restart in ([False] if corrupt or soak_seconds else [False, True]):
            tag = ("dedicated-corrupt" if corrupt else "dedicated-soak" if soak_seconds
                   else "dedicated-restart" if restart else "dedicated")
            game = [arg if arg != "forgeclient" else "forgeserver" for arg in self.neo["arguments"]["game"]]
            args = ["-Xmx1500m", "-Dio.netty.eventLoopThreads=4",
                    f"-Xlog:class+load=info:file={tag}-classes.log",
                    f"-Dquestprobe.restart={str(restart).lower()}", f"-Dquestprobe.noTcp={str(no_tcp).lower()}",
                    f"-Dquestprobe.corrupt={str(corrupt).lower()}",
                    f"-Dquestprobe.soakSeconds={soak_seconds}",
                    *jvm, "-classpath", os.pathsep.join(cp), self.neo["mainClass"],
                    *game, "--nogui"]
            self.launch(run, tag, args, "QUESTKEEPER_DEDICATED_PASSED", timeout=soak_seconds + 160)
            if not restart and not corrupt and not soak_seconds and "]: Assigned description" not in (self.root / f"{tag}.log").read_text(
                    encoding="utf-8", errors="replace"):
                raise AssertionError("Admin status did not display the assigned description")
            loaded = (run / f"{tag}-classes.log").read_text(encoding="utf-8", errors="replace")
            if "dev.solmara.questkeeper.client." in loaded:
                raise AssertionError("Dedicated server loaded a Questkeeper client class")
            print("PASS Dedicated runtime did not load any Questkeeper client classes")
        if corrupt:
            assert damaged.read_bytes() == invalid_save, "Dedicated boot overwrote protected corrupt data"
            print("PASS Dedicated shutdown preserved the malformed save byte for byte")

    def client(self, seed, pack_mods, pack_exclusions, pack_control, gui_audit):
        run = self.root / "client"
        self.fixture(run)
        if pack_control:
            (run / "mods" / self.jar.name).unlink()
        if pack_mods:
            for jar in pack_mods.glob("*.jar"):
                if jar.name.startswith(("questkeeper-", "questkeeperprobe-", *pack_exclusions)):
                    continue
                shutil.copy2(jar, run / "mods")
        natives = run / "natives"
        natives.mkdir(exist_ok=True)
        for jar in self.libraries.values():
            if jar.is_file() and jar.name.endswith("natives-windows.jar"):
                with zipfile.ZipFile(jar) as archive:
                    for name in archive.namelist():
                        if name.endswith(".dll"):
                            (natives / Path(name).name).write_bytes(archive.read(name))
        target = run / "saves" / "questprobe"
        if not target.exists():
            exclusions = ["session.lock", "playerdata", "stats", "advancements"]
            if gui_audit not in ("upgrade", "beta-upgrade"):
                exclusions.append("questkeeper.json")
            shutil.copytree(seed, target, ignore=shutil.ignore_patterns(*exclusions))
            if gui_audit == "capacity":
                seed_capacity(target)
        other = run / "saves" / "questprobe-other"
        if gui_audit == "worlds" and not other.exists():
            shutil.copytree(seed, other, ignore=shutil.ignore_patterns("session.lock", "playerdata", "stats",
                                                                    "advancements", "questkeeper.json"))
        (run / "options.txt").write_text(
            "onboardAccessibility:false\npauseOnLostFocus:false\ntutorialStep:none\n"
            "renderDistance:4\nsimulationDistance:4\nguiScale:2\n",
            encoding="utf-8",
        )
        jvm, modules = self.jvm(self.install / "libraries")
        cp = [jar.as_posix() for jar in self.libraries.values() if jar.is_file() and jar.as_posix() not in modules]
        cp.append((self.install / f"versions/{self.version}/{self.version}.jar").as_posix())
        for restart in ([False] if pack_mods or gui_audit else [False, True]):
            tag = "client-pack" if pack_mods else "client-restart" if restart else "client"
            args = ["-Xmx8G" if pack_mods else "-Xmx2G",
                    "-Dio.netty.eventLoopThreads=4", f"-Dquestprobe.restart={str(restart).lower()}",
                    f"-Dquestprobe.pack={str(bool(pack_mods)).lower()}",
                    f"-Dquestprobe.packControl={str(pack_control).lower()}",
                    f"-Dquestprobe.guiAudit={gui_audit or ''}",
                    "-Djava.library.path=" + natives.as_posix(), "-classpath", os.pathsep.join(cp),
                    *jvm, self.neo["mainClass"], *self.neo["arguments"]["game"], "--gameDir", run,
                    "--username", "QuestProbe", "--version", self.version, "--uuid", TEST_PLAYER,
                    "--accessToken", "0", "--userType", "legacy", "--assetsDir", self.install / "assets",
                    "--assetIndex", version(self.install, "1.21.1")["assetIndex"]["id"],
                    "--quickPlaySingleplayer", "questprobe", "--width", "760", "--height", "540"]
            self.launch(run, tag, args, "QUESTKEEPER_CLIENT_PASSED",
                        timeout=240 if pack_mods or gui_audit == "worlds" else 160)


def main():
    sys.stdout.reconfigure(errors="backslashreplace")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--minecraft-install", type=Path, required=True)
    parser.add_argument("--java-home", type=Path, required=True)
    parser.add_argument("--directory", type=Path, required=True)
    parser.add_argument("--model", action="store_true")
    parser.add_argument("--storage-audit", action="store_true")
    parser.add_argument("--reproduce-storage", action="store_true")
    parser.add_argument("--soak-minutes", type=int)
    parser.add_argument("--benchmark", action="store_true")
    parser.add_argument("--hud-preferences", action="store_true")
    parser.add_argument("--jar", type=Path)
    parser.add_argument("--neoforge", default="21.1.250")
    parser.add_argument("--server-libraries", type=Path)
    parser.add_argument("--client-world-seed", type=Path)
    parser.add_argument("--gui-audit",
                          choices=("baseline", "release", "rate-limit", "worlds", "write-failure", "upgrade", "capacity", "admin",
                                   "rp-commands", "beta-upgrade"))
    parser.add_argument("--client-pack-mods", type=Path)
    parser.add_argument("--pack-exclude-prefix", action="append", default=[])
    parser.add_argument("--pack-control", action="store_true")
    parser.add_argument("--no-tcp", action="store_true")
    parser.add_argument("--corrupt-server", action="store_true")
    parser.add_argument("--server-soak-seconds", type=int, default=0)
    args = parser.parse_args()
    checks = Checks(args.minecraft_install.resolve(), args.java_home.resolve(), args.directory.resolve(),
                    args.jar.resolve() if args.jar else None, args.neoforge)
    if args.model:
        checks.model()
    if args.storage_audit or args.reproduce_storage:
        checks.storage_audit(args.reproduce_storage)
    if args.soak_minutes:
        checks.storage_audit(False, args.soak_minutes)
    if args.benchmark:
        checks.storage_audit(benchmark=True)
    if args.hud_preferences:
        checks.hud_preferences()
    if args.server_libraries:
        checks.server(args.server_libraries, args.no_tcp, args.corrupt_server, args.server_soak_seconds)
    if args.client_world_seed:
        checks.client(args.client_world_seed, args.client_pack_mods, args.pack_exclude_prefix, args.pack_control,
                      args.gui_audit)


if __name__ == "__main__":
    main()
