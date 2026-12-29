"""Refresh an existing capture bundle with the verified release and the wiki server kit."""

import argparse
import hashlib
import io
import json
from pathlib import Path, PurePosixPath
import re
import zipfile

ROOT = Path(__file__).resolve().parents[3]
DOCS = ROOT / "docs"
KIT = "服务端部署/"
LINK = "开服请先读[搜打撤服务端部署指南](服务端部署/部署指南.html)。同目录附独立试玩、Velocity 双后端和世界标记模板。已有生电存档不要添加搜打撤标记。"


def check(ok, label):
    if not ok:
        raise ValueError(label)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def safe(name):
    path = PurePosixPath(name)
    check(not path.is_absolute() and path.as_posix() == name and ".." not in path.parts
          and "\\" not in name and ":" not in name, name)
    return name


def verified(path, expected):
    data = path.read_bytes()
    check(digest(data) == expected, path)
    return data


def write_new(target, files):
    """Create only new archives. Never replace the source or a reviewer's working copy."""
    checks = {}
    with zipfile.ZipFile(target, "x", zipfile.ZIP_DEFLATED, compresslevel=4) as archive:
        for name, data in sorted(files.items()):
            archive.writestr(safe(name), data)
            checks[name] = digest(data)
    with zipfile.ZipFile(target) as archive:
        check(len(archive.infolist()) == len(files), target)
        for name, value in checks.items():
            check(digest(archive.read(name)) == value, name)
    print(target.name, len(files), digest(target.read_bytes()))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("preview", type=Path, help="Extracted preview with SHA256SUMS.txt")
    parser.add_argument("destination", type=Path, help="Output directory for two new ZIP files")
    args = parser.parse_args()
    manifest = json.loads((ROOT / "documentation/manifest.json").read_text("utf-8"))
    version = manifest["version"]
    check(re.fullmatch(r"\d+\.\d+\.\d+", version), version)
    site = {"docs/" + safe(name): verified(DOCS / name, value)
            for name, value in manifest["websiteFiles"].items()}
    for name, value in manifest["files"].items():
        site["documentation/" + safe(name)] = verified(ROOT / "documentation" / name, value)
    files = {}
    for line in (args.preview / "SHA256SUMS.txt").read_text("utf-8").splitlines():
        value, name = line.split("  ", 1)
        check(name not in files and name != "SHA256SUMS.txt", name)
        files[safe(name)] = verified(args.preview / name, value)
    check(set(files) | {"SHA256SUMS.txt"} == {
        p.relative_to(args.preview).as_posix() for p in args.preview.rglob("*") if p.is_file()
    }, "Unexpected files in the source preview")
    release = f"CSU-YSU-contribution-system-{version}-release.json"
    current = ROOT / "code/build/libs"
    shipped = json.loads(files[release])
    latest = json.loads((current / release).read_bytes())
    check((shipped["build"], shipped["version"], shipped["migration"]) ==
          (latest["build"], version, latest["migration"]), "Capture build differs from release")
    for name, value in latest["sha256"].items():
        check(digest(files[name]) == shipped["sha256"][name], name)
        files[name] = verified(current / safe(name), value)
    files[release] = (current / release).read_bytes()
    check(files["搜打撤物品设计表.xlsx"] == site["docs/raid-items.xlsx"], "Workbook changed")
    for key, data in site.items():
        if key.endswith(".webp"):
            check(data == files["战斗实录/" + PurePosixPath(key).name], key)
    with zipfile.ZipFile(io.BytesIO(site["docs/raid-server-kit.zip"])) as kit:
        for key in kit.namelist():
            check(key == "部署指南.html" or key.endswith(".example"), key)
            files[KIT + safe(key)] = kit.read(key)
    guide = files["试玩说明.md"].decode("utf-8")
    if LINK not in guide:
        marker = "## 三分钟内熟悉界面"
        check(marker in guide, "No preview instructions")
        guide = guide.replace(marker, LINK + "\n\n" + marker, 1)
        files["试玩说明.md"] = guide.encode("utf-8")
    files["SHA256SUMS.txt"] = "".join(
        f"{digest(data)}  {name}\n" for name, data in sorted(files.items())
    ).encode("utf-8")
    args.destination.mkdir(exist_ok=True, parents=True)
    write_new(args.destination / f"{version}-raid-preview.zip", files)
    write_new(args.destination / f"贡献值模组-{version}-离线维基.zip", site)


if __name__ == "__main__":
    main()
