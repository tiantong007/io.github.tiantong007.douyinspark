#!/usr/bin/env python3
"""计算 APK 构建输入的稳定源码指纹。

只覆盖会影响 APK 的 android/ 源码与资源，排除构建缓存、签名文件和本机路径。
指纹只用于判断当前源码是否仍对应已有构建，不把提交记录当作唯一依据。
"""

import argparse
import hashlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

EXCLUDED_DIRS = {".gradle", ".kotlin", ".idea", ".cxx", ".externalNativeBuild", "build"}
EXCLUDED_FILE_NAMES = {"local.properties", "release-signing.properties"}
EXCLUDED_SUFFIXES = {".apk", ".idsig", ".keystore", ".jks", ".p12", ".iml", ".log"}
FLAVOR_EXCLUDES = {
    "lite": ("android/core-tools/", "android/app/src/full/"),
    "full": ("android/app/src/lite/",),
}


def source_files(root: Path = ROOT, flavor: str = "full"):
    if flavor not in FLAVOR_EXCLUDES:
        raise ValueError(f"未知 flavor：{flavor}")
    android = Path(root) / "android"
    if not android.is_dir():
        raise FileNotFoundError(f"找不到 android 目录：{android}")
    excludes = FLAVOR_EXCLUDES[flavor]
    for path in sorted(android.rglob("*")):
        if not path.is_file():
            continue
        rel = path.relative_to(root).as_posix()
        if any(part in EXCLUDED_DIRS for part in path.relative_to(root).parts):
            continue
        if path.name in EXCLUDED_FILE_NAMES or path.suffix.lower() in EXCLUDED_SUFFIXES:
            continue
        if any(rel.startswith(prefix) for prefix in excludes):
            continue
        yield rel, path


def compute_source_sha256(root: Path = ROOT, flavor: str = "full") -> str:
    digest = hashlib.sha256()
    for rel, path in source_files(root, flavor):
        data = path.read_bytes()
        digest.update(rel.encode("utf-8"))
        digest.update(b"\0")
        digest.update(len(data).to_bytes(8, "big"))
        digest.update(data)
    return digest.hexdigest()


def main():
    parser = argparse.ArgumentParser(description="计算 Android 构建源码指纹")
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--flavor", choices=sorted(FLAVOR_EXCLUDES), default="full")
    args = parser.parse_args()
    print(compute_source_sha256(args.root, args.flavor))


if __name__ == "__main__":
    main()
