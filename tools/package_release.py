"""Verify and package a compiled Questkeeper release with the corresponding source."""

import argparse
import hashlib
import shutil
import stat
import tomllib
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

from build_offline import OUTPUT, PROJECT


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    parser.add_argument("jar", type=Path)
    args = parser.parse_args()
    release = OUTPUT.removeprefix("questkeeper-1.21.1-").removesuffix(".jar")
    docs = ("README.md", "CHANGELOG.md", "TESTING.md", "CURSEFORGE.md")
    notices = ("LICENSE", "COPYRIGHT")
    jar = args.jar.resolve()
    assert jar.name == OUTPUT
    with ZipFile(jar) as archive:
        assert archive.testzip() is None
        meta = tomllib.loads(archive.read("META-INF/neoforge.mods.toml").decode())
        assert meta["mods"][0]["modId"] == "questkeeper"
        assert meta["mods"][0]["version"] == release
        assert meta["license"] == "GPL-3.0-only"
        for notice in notices:
            assert archive.read(f"META-INF/{notice}") == (PROJECT / notice).read_bytes()
    assert f"version = '{release}'" in (PROJECT / "build.gradle").read_text(encoding="utf-8")

    destination = args.destination.resolve()
    destination.mkdir(parents=True, exist_ok=True)
    if jar != destination / OUTPUT:
        shutil.copyfile(jar, destination / OUTPUT)
    for doc in docs:
        shutil.copyfile(PROJECT / doc, destination / f"Questkeeper-{release}-{doc}")

    files = [PROJECT / name for name in (".gitignore", "settings.gradle", "build.gradle", "gradlew",
                                         "gradlew.bat", *docs, *notices)]
    for root in ("src", "checks", "gradle", "tools"):
        files.extend(path for path in (PROJECT / root).rglob("*")
                     if path.is_file() and "__pycache__" not in path.parts)
    name = f"Questkeeper-{release}-GitHub-Source.zip"
    with ZipFile(destination / name, "w", ZIP_DEFLATED) as archive:
        for path in sorted(files):
            relative = path.relative_to(PROJECT).as_posix()
            info = ZipInfo(relative)
            info.create_system = 3
            info.external_attr = (stat.S_IFREG | (0o755 if relative == "gradlew" else 0o644)) << 16
            info.compress_type = ZIP_DEFLATED
            contents = path.read_bytes()
            if relative == "gradlew":
                contents = contents.replace(b"\r\n", b"\n")
            archive.writestr(info, contents)
    with ZipFile(destination / name) as archive:
        assert archive.testzip() is None
    digest = hashlib.sha256(jar.read_bytes()).hexdigest()
    (destination / f"{OUTPUT}.sha256").write_text(f"{digest}  {OUTPUT}\n", encoding="ascii")
    print(f"{OUTPUT} SHA-256 {digest}")
    print(destination / name)


if __name__ == "__main__":
    main()
