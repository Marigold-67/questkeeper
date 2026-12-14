"""Compile and package Questkeeper with cached Minecraft 1.21.1 / NeoForge 21.1.250 libraries."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile


VERSION = "neoforge-21.1.250"
OUTPUT = "questkeeper-1.21.1-0.2.3-beta.1.jar"
PROJECT = Path(__file__).resolve().parents[1]


def launcher_libraries(install, version):
    manifest = install / "versions" / version / f"{version}.json"
    data = json.loads(manifest.read_text(encoding="utf-8"))
    libraries = launcher_libraries(install, data["inheritsFrom"]) if "inheritsFrom" in data else {}
    for library in data.get("libraries", []):
        name = library["name"].split(":")
        artifact = library.get("downloads", {}).get("artifact", {})
        if "path" in artifact:
            libraries[tuple(name[:2] + name[3:])] = install / "libraries" / artifact["path"]
    return libraries


def compile_classpath(install, version=VERSION):
    libraries = install / "libraries"
    neo = libraries / f"net/neoforged/neoforge/{version.removeprefix('neoforge-')}/{version}"
    minecraft = libraries / "net/minecraft/client/1.21.1-20240808.144430"
    primary = [
        neo.with_name(neo.name + "-client.jar"),
        minecraft / "client-1.21.1-20240808.144430-srg.jar",
        neo.with_name(neo.name + "-universal.jar"),
    ]
    for jar in primary:
        if not jar.is_file():
            raise FileNotFoundError(f"Required cached library is missing: {jar}")
    return primary + [jar for jar in launcher_libraries(install, version).values() if jar.is_file()]


def write_args(path, arguments):
    lines = ['"' + str(item).replace("\\", "/") + '"' for item in arguments]
    path.write_text("\n".join(lines), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--minecraft-install", type=Path, required=True)
    parser.add_argument("--java-home", type=Path, required=True)
    parser.add_argument("--output-dir", type=Path, default=PROJECT / "build" / "libs")
    args = parser.parse_args()
    javac = args.java_home.resolve() / "bin" / ("javac.exe" if os.name == "nt" else "javac")
    destination = args.output_dir.resolve() / OUTPUT
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as temp:
        temporary = Path(temp)
        classes = temporary / "classes"
        argfile = temporary / "compile.args"
        write_args(argfile, [
            "--release", "21", "-encoding", "UTF-8", "-proc:none", "-d", classes,
            "-classpath", os.pathsep.join(map(str, compile_classpath(args.minecraft_install.resolve()))),
            *sorted((PROJECT / "src/main/java").rglob("*.java")),
        ])
        subprocess.run([str(javac), "@" + str(argfile)], check=True)
        output = temporary / OUTPUT
        with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            archive.writestr(zipfile.ZipInfo("META-INF/MANIFEST.MF"), "Manifest-Version: 1.0\r\n\r\n")
            for name in ("LICENSE", "COPYRIGHT"):
                archive.writestr(zipfile.ZipInfo("META-INF/" + name), (PROJECT / name).read_bytes())
            for root in (classes, PROJECT / "src/main/resources"):
                for path in sorted(root.rglob("*")):
                    if path.is_file():
                        archive.writestr(zipfile.ZipInfo(path.relative_to(root).as_posix()), path.read_bytes())
        output.replace(destination)
    print(destination)


if __name__ == "__main__":
    main()
