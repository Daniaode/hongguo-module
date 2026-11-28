#!/usr/bin/env python3
"""Build a lightweight class index from `dexdump -f` output.

Output format (class header first, then its members):

    CLASS <dotted.Name> super <dotted.Super>
     F <field>:<type desc>
     M <method>(<params>)<ret>

Each class block is buffered and emitted when the next class descriptor
appears, so members never leak into the neighbouring class.

Usage:
    python3 dexindex.py --dexdir DIR --dexdump /path/to/dexdump -o index.txt
    dexdump -f classes*.dex | python3 dexindex.py > index.txt
"""
import argparse
import shutil
import subprocess
import sys
from pathlib import Path

CLASS = "  Class descriptor  : '"
SUPER = "  Superclass        : '"
NAME = "name          : '"
TYPE = "type          : '"


class Emitter:
    def __init__(self, out):
        self.out = out
        self.name = None
        self.super = ""
        self.members = []

    def flush(self):
        if self.name is None:
            return
        self.out.write("CLASS %s super %s\n" % (self.name, self.super))
        for line in self.members:
            self.out.write(line)
        self.name = None
        self.members = []

    def feed(self, stream):
        pending = None
        for line in stream:
            if line.startswith(CLASS):
                self.flush()
                self.name = line.split("'")[1].strip("L;").replace("/", ".")
                self.super = ""
                pending = None
                continue
            if self.name is None:
                continue
            if line.startswith(SUPER):
                self.super = line.split("'")[1].strip("L;").replace("/", ".")
                continue
            s = line.strip()
            if s.startswith(NAME):
                pending = s.split("'")[1]
                continue
            if pending is not None and s.startswith(TYPE):
                typ = s.split("'")[1]
                if typ.startswith("("):
                    self.members.append(" M %s%s\n" % (pending, typ))
                else:
                    self.members.append(" F %s:%s\n" % (pending, typ))
                pending = None
        self.flush()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dexdir")
    ap.add_argument("--dexdump", default="dexdump")
    ap.add_argument("--pattern", default="classes*.dex")
    ap.add_argument("-o", "--output")
    args = ap.parse_args()
    out = open(args.output, "w", encoding="utf-8") if args.output else sys.stdout
    try:
        em = Emitter(out)
        if args.dexdir:
            dump = args.dexdump
            if not Path(dump).exists():
                dump = shutil.which(dump) or dump
            for dex in sorted(Path(args.dexdir).glob(args.pattern)):
                with subprocess.Popen([dump, "-f", str(dex)], stdout=subprocess.PIPE,
                                      text=True, errors="replace") as p:
                    em.feed(p.stdout)
                em.flush()
        else:
            em.feed(sys.stdin)
    finally:
        if args.output:
            out.close()


if __name__ == "__main__":
    main()
