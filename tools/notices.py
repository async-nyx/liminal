#!/usr/bin/env python3
"""Builds ios/licenses/THIRD-PARTY-NOTICES.txt, the notices the iOS app shows in
About -> Licenses and source and ships in its bundle (GPL-3.0 and the MIT/ISC/OFL/Apache notices
of what it includes). Run from the repository root:  python3 tools/notices.py
Only reads files in this repository; the output is deterministic (verify/ checks it is current).
"""
import re
from pathlib import Path

root = Path(__file__).resolve().parent.parent


def read(p):
    return (root / p).read_text(encoding="utf-8").replace("\r\n", "\n")


engine = read("ios/engine/engine.js")
ejs_block = re.search(r"/\*!\n \* SPDX-License-Identifier: Unlicense.*?\*/", engine, re.S).group(0)
ejs_text = "\n".join(line[3:] if line.startswith(" * ") else line.lstrip(" *") for line in ejs_block.splitlines()[1:-1])

UNLICENSE = """This is free and unencumbered software released into the public domain.

Anyone is free to copy, modify, publish, use, compile, sell, or distribute this software, either in
source code form or as a compiled binary, for any purpose, commercial or non-commercial, and by any
means.

In jurisdictions that recognize copyright laws, the author or authors of this software dedicate any
and all copyright interest in the software to the public domain. We make this dedication for the
benefit of the public at large and to the detriment of our heirs and successors. We intend this
dedication to be an overt act of relinquishment in perpetuity of all present and future rights to
this software under copyright law.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE
SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

For more information, please refer to <https://unlicense.org/>"""

APACHE_COMPONENTS = [
    ("Kotlin standard library and Kotlin/Native runtime", "JetBrains s.r.o. and Kotlin Programming Language contributors"),
    ("kotlinx.coroutines 1.10.2", "JetBrains s.r.o. and contributors"),
    ("kotlinx.serialization 1.9.0", "JetBrains s.r.o. and contributors"),
    ("Compose Multiplatform 1.8.2 (runtime, foundation, ui, material3)", "JetBrains s.r.o. and The Android Open Source Project"),
    ("Ktor client 3.1.3 (Darwin engine)", "JetBrains s.r.o. and contributors"),
    ("Coil 3.2.0", "Coil Contributors"),
    ("Okio 3.10.2", "Square, Inc."),
    ("Material Symbols (icon shapes, Symbols.kt)", "Google LLC"),
]

out = []
w = out.append
w("LIMINAL - LICENSES AND NOTICES")
w("=" * 72)
w("")
w("Liminal is free software: you can redistribute it and/or modify it under the terms of the GNU")
w("General Public License version 3 as published by the Free Software Foundation (GPL-3.0-only).")
w("It comes with ABSOLUTELY NO WARRANTY. The full license text is at the end of this file.")
w("")
w("Liminal is a fork of TubeHaus by biolend83 (https://github.com/biolend83/tubehaus),")
w("GPL-3.0, from branch ios-app at commit 63ccbfaa25f43c389a53efee94e8e420e0c45939.")
w("Copyright (C) the TubeHaus contributors. Changes for Liminal copyright (C) the Liminal contributors.")
w("The complete corresponding source code of this build is available from the person who gave you")
w("the app, and from Liminal's own repository once it is published (see NOTICE.md in the source).")
w("")
w("Liminal is not affiliated with, endorsed by or sponsored by YouTube or Google.")
w("")
w("Components included in the app")
w("-" * 72)
w("- googlevideo (MIT) and bgutils-js (MIT), by LuanRT: inside sabr-page.js")
w("- yt-dlp EJS solver 0.8.0 (Unlicense), with meriyah 6.1.4 (ISC) and astring (MIT): inside")
w("  engine.js, yt.solver.lib.min.js and yt.solver.core.min.js")
w("- Pretendard typeface (SIL Open Font License 1.1): PretendardVariable.ttf, see Pretendard-OFL.txt")
for name, holder in APACHE_COMPONENTS:
    w(f"- {name} (Apache License 2.0), copyright {holder}")
w("")
w("=" * 72)
w("googlevideo, bgutils-js (MIT)")
w("=" * 72)
w(read("common/sabr/LICENSES.txt").strip())
w("")
w("=" * 72)
w("yt-dlp EJS solver (Unlicense) and its bundled dependencies")
w("=" * 72)
w(ejs_text.strip())
w("")
w("--- Unlicense (yt-dlp EJS) ---")
w(UNLICENSE)
w("")
w("=" * 72)
w("Pretendard (SIL Open Font License 1.1)")
w("=" * 72)
w(read("common/fonts/Pretendard-OFL.txt").strip())
w("")
w("=" * 72)
w("Apache License 2.0 (components listed above)")
w("=" * 72)
w(read("tools/licenses/Apache-2.0.txt").strip())
w("")
w("=" * 72)
w("GNU GENERAL PUBLIC LICENSE, version 3 (Liminal and TubeHaus)")
w("=" * 72)
w(read("LICENSE").strip())
w("")

target = root / "ios/licenses/THIRD-PARTY-NOTICES.txt"
target.write_text("\n".join(out), encoding="utf-8", newline="\n")
print(f"wrote {target.relative_to(root)} ({target.stat().st_size} bytes)")
