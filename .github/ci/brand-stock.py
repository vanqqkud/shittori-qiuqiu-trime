# SPDX-License-Identifier: GPL-3.0-or-later
# Only the two upstream fallback themes in the build tree. No user folders.
from pathlib import Path
for name in ("trime.yaml", "tongwenfeng.trime.yaml"):
    f = Path("app/src/main/assets/shared") / name
    v = f.read_text()
    target = "com.osfans.trime.qiuqiu.manual.v11"
    activity = target + "/com.osfans.trime.ui.main.MainActivity"
    v = v.replace('option: "com.osfans.trime/.ui.main.MainActivity"', 'option: "' + activity + '"')
    v = v.replace('option: "com.osfans.trime"', 'option: "' + target + '"')
    v = v.replace("label: 同文網址", "label: 输入法名称").replace("label: 同文組件", "label: 球球设置")
    v = v.replace("label: 同文主頁", "label: 球球主页").replace("label: 同文,", "label: 球球,")
    v = v.replace("commit: https://github.com/osfans/trime", "commit: 球球同文")
    v = v.replace("https://github.com/osfans/trime/wiki/trime.yaml-詳解", activity)
    v = v.replace("https://github.com/osfans/trime", activity)
    f.write_text(v)
