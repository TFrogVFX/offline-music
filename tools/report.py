"""Runs a build and puts its errors into the build's check results, where they are easy to find.

Usage: python3 tools/report.py <command ...>
"""
import glob
import re
import subprocess
import sys
import xml.etree.ElementTree as ET


def note(kind, title, text):
    text = text[:60000].replace("%", "%25").replace("\r", "").replace("\n", "%0A")
    print(f"::{kind} title={title}::{text}", flush=True)


if __name__ == "__main__":
    lines = []
    p = subprocess.Popen(sys.argv[1:], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
    for line in p.stdout:
        print(line, end="", flush=True)
        lines.append(line.rstrip())
    code = p.wait()
    if code:
        bad = [x for x in lines if re.search(r"^e: |error:|ERROR|FAILED|^\* What went wrong|^> |Exception", x)]
        for f in glob.glob("app/build/test-results/**/*.xml", recursive=True):
            for c in ET.parse(f).getroot().iter("testcase"):
                if c.find("failure") is not None:
                    bad.append(f"{c.get('classname')}.{c.get('name')}: {(c.find('failure').text or '')[:600]}")
        note("error", "Build", "\n".join(bad[:150]) or "\n".join(lines[-60:]))
    sys.exit(code)
