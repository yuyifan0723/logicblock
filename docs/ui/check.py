#!/usr/bin/env python3
"""语法自检：把 HTML 内联 <script> 抽出来交给 node --check。
用法：python check.py [文件...]（不给参数就查本目录所有 .html）"""
import re, subprocess, sys, tempfile, pathlib, os

here = pathlib.Path(__file__).parent
args = sys.argv[1:] or sorted(p.name for p in here.glob("*.html"))
bad = 0
for name in args:
    path = (here / name) if not os.path.isabs(name) else pathlib.Path(name)
    src = path.read_text(encoding="utf-8", errors="replace")
    blocks = re.findall(r"<script[^>]*>(.*?)</script>", src, re.S)
    if not blocks:
        print(f"[SKIP] {path.name}：没有内联脚本")
        continue
    for i, code in enumerate(blocks):
        with tempfile.NamedTemporaryFile("w", suffix=".js", delete=False, encoding="utf-8") as f:
            f.write(code)
            tmp = f.name
        r = subprocess.run(["node", "--check", tmp], capture_output=True, text=True)
        os.unlink(tmp)
        if r.returncode == 0:
            print(f"[ OK ] {path.name} script#{i} ({len(code)} 字符)")
        else:
            bad += 1
            print(f"[FAIL] {path.name} script#{i}")
            print("       " + r.stderr.strip().replace("\n", "\n       ")[:900])
print(f"\n{len(args)} 个文件，{bad} 处语法错误")
sys.exit(1 if bad else 0)
