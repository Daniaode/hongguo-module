#!/usr/bin/env python3
"""Verify an HGModule v2 adaptation profile against a DEX class index.

The profile already carries its own contract: every feature has `delegates`
with kind=class|method|field and a descriptor. This re-checks all of them
against a fresh host so a port to a new version produces a precise verdict
instead of a guess.

Usage:
  profile-verify.py --profile FILE --index NAME=FILE [--index ...]
"""
import argparse
import re
from pathlib import Path


def load_index(path):
    classes = {}
    cur = None
    with open(path, encoding="utf-8", errors="replace") as f:
        for line in f:
            if line.startswith("CLASS "):
                parts = line.split()
                cur = parts[1]
                classes[cur] = {"super": parts[3] if len(parts) > 3 else "",
                                "fields": {}, "methods": []}
            elif cur is not None and line.startswith(" F "):
                name, typ = line[3:].strip().split(":", 1)
                classes[cur]["fields"][name] = typ
            elif cur is not None and line.startswith(" M "):
                classes[cur]["methods"].append(line[3:].strip())
    return classes


def dot(desc):
    """Lcom/x/Y; -> com.x.Y ; keeps arrays/primitives as is."""
    if desc.startswith("L") and desc.endswith(";"):
        return desc[1:-1].replace("/", ".")
    return desc


def chain(classes, name):
    seen = set()
    while name in classes and name not in seen:
        seen.add(name)
        yield classes[name]
        name = classes[name]["super"]


def check(classes, d):
    kind, desc = d["kind"], d["descriptor"]
    if kind == "resource":
        return None  # resource ids are not in the dex
    if kind == "class":
        target = dot(desc)
        return ("ok" if target in classes else "MISSING CLASS", target)
    if "->" not in desc:
        return ("BAD DESC", desc)
    owner, member = desc.split("->", 1)
    owner = dot(owner)
    if owner not in classes:
        return ("MISSING OWNER", owner)
    if kind == "field":
        name, _, typ = member.partition(":")
        for c in chain(classes, owner):
            if name in c["fields"]:
                actual = c["fields"][name]
                return ("ok" if not typ or actual == typ else f"TYPE {actual} != {typ}",
                        f"{owner}.{name}")
        return ("MISSING FIELD", f"{owner}.{name}")
    if kind == "method":
        # name(params)ret
        m = re.match(r"(.+?)\((.*)\)(.*)$", member)
        if not m:
            return ("BAD METHOD DESC", member)
        name, params, ret = m.groups()
        sig = name + "(" + params + ")" + ret
        for c in chain(classes, owner):
            if sig in c["methods"]:
                return ("ok", f"{owner}::{sig}")
        # try without return type (kotlin/covariant returns differ between versions)
        loose = [x for c in chain(classes, owner) for x in c["methods"]
                 if x.startswith(name + "(" + params + ")")]
        if loose:
            return (f"RET {loose[0].split(')')[-1]} != {ret}", f"{owner}::{sig}")
        return ("MISSING METHOD", f"{owner}::{sig}")
    return ("UNKNOWN KIND", kind)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--profile", required=True)
    ap.add_argument("--index", action="append", required=True)
    ap.add_argument("--quiet-ok", action="store_true")
    args = ap.parse_args()

    import json
    profile = json.loads(Path(args.profile).read_text(encoding="utf-8"))
    for spec in args.index:
        label, _, file = spec.partition("=")
        classes = load_index(file)
        ok = bad = other = 0
        print(f"\n===== {label} ({len(classes)} classes)  profile={profile['profileId']}")
        for feat in profile["features"]:
            rows = []
            for d in feat["delegates"]:
                res = check(classes, d)
                if res is None:
                    continue
                status, what = res
                if status == "ok":
                    ok += 1
                else:
                    bad += 1
                    rows.append((status, d["key"], what))
            if rows:
                print(f"  [{feat['id']}] {feat['outcome']} -> {len(rows)} broken of {len(feat['delegates'])}")
                for status, key, what in rows:
                    print(f"      {status:16s} {key:26s} {what}")
        print(f"  TOTAL ok={ok} broken={bad}")


if __name__ == "__main__":
    main()
