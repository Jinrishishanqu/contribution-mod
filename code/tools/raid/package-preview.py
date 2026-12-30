"""Package a verified Velocity deployment or refresh an existing capture bundle."""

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


def with_checksums(files):
    files["SHA256SUMS.txt"] = "".join(
        f"{digest(data)}  {name}\n" for name, data in sorted(files.items())
    ).encode("utf-8")
    return files


def velocity_bundle(destination, manifest, version):
    """Only package declared release artifacts and public templates, never server directories."""
    libs = ROOT / "code/build/libs"
    prefix = f"CSU-YSU-contribution-system-{version}"
    release = prefix + "-release.json"
    mod = prefix + ".jar"
    pack = f"CSU-YSU-items-{version}-resource-pack.zip"
    raw = (libs / release).read_bytes()
    info = json.loads(raw)
    check(info["version"] == version and set(info["sha256"]) == {mod, pack}, release)
    check(re.fullmatch("[0-9a-f]{16}", info["build"]), "Invalid build id")
    jar = verified(libs / mod, info["sha256"][mod])
    resources = verified(libs / pack, info["sha256"][pack])
    with zipfile.ZipFile(io.BytesIO(jar)) as artifact:
        check(artifact.read("contribution-build.txt").decode()[:16] == info["build"], "Build stamp")
        check(artifact.read("contribution-packs/items-resource-pack.zip") == resources, "Pack mismatch")
        check(json.loads(artifact.read("fabric.mod.json"))["version"] == version, mod)

    properties = dict(line.split("=", 1) for line in
                      (ROOT / "code/gradle.properties").read_text("utf-8").splitlines()
                      if "=" in line and not line.startswith("#"))
    check(properties["mod_version"] == version, "Rebuild the mod and documentation first")
    api_version = properties["fabric_api_version"]
    cache = ROOT / ".gradle-home/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api"
    candidates = list((cache / api_version).glob(f"*/fabric-api-{api_version}.jar"))
    check(len(candidates) == 1, "Expected exactly one Fabric API artifact in the project cache")
    api = candidates[0]
    api_data = api.read_bytes()
    check(hashlib.sha1(api_data).hexdigest() == api.parent.name, api)
    with zipfile.ZipFile(io.BytesIO(api_data)) as fabric:
        license_text = fabric.read("LICENSE-fabric-api")
        metadata = json.loads(fabric.read("fabric.mod.json"))
        check(metadata["id"] == "fabric-api" and metadata["version"] == api_version, api)

    sha1 = hashlib.sha1(resources).hexdigest()
    files = {
        "先读我.md": (ROOT / "design/infrastructure/velocity.md").read_bytes(),
        "共用模组/" + mod: jar,
        "缺少依赖时才装/" + api.name: api_data,
        "缺少依赖时才装/LICENSE-fabric-api.txt": license_text,
        "原版客户端/" + pack: resources,
        "原版客户端/校验值.txt": f"resource-pack-sha1={sha1}\n".encode(),
        "验收/" + release: raw,
        "验收/数据库只读核对.sql": (ROOT / "code/tools/raid/velocity-check.sql").read_bytes(),
    }
    name = "raid-server-kit.zip"
    kit = verified(DOCS / name, manifest["websiteFiles"][name])
    with zipfile.ZipFile(io.BytesIO(kit)) as archive:
        for entry in archive.namelist():
            check(entry == "部署指南.html" or entry.endswith(".example"), entry)
            files[KIT + safe(entry)] = archive.read(entry)
    destination.mkdir(exist_ok=True, parents=True)
    target = destination / f"{version}-Velocity-{info['build'][:8]}.zip"
    write_new(target, with_checksums(files))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--velocity", action="store_true", help="Build a server deployment without captures")
    parser.add_argument("preview", nargs="?", type=Path, help="Extracted preview with SHA256SUMS.txt")
    parser.add_argument("destination", type=Path, help="Output directory for new ZIP files")
    args = parser.parse_args()
    manifest = json.loads((ROOT / "documentation/manifest.json").read_text("utf-8"))
    version = manifest["version"]
    check(re.fullmatch(r"\d+\.\d+\.\d+", version), version)
    if args.velocity:
        if args.preview:
            parser.error("--velocity takes only a destination directory")
        return velocity_bundle(args.destination, manifest, version)
    if not args.preview:
        parser.error("Supply a preview directory or use --velocity")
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
    with_checksums(files)
    args.destination.mkdir(exist_ok=True, parents=True)
    write_new(args.destination / f"{version}-raid-preview.zip", files)
    write_new(args.destination / f"贡献值模组-{version}-离线维基.zip", site)


if __name__ == "__main__":
    main()
