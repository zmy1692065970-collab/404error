# -*- coding: utf-8 -*-
"""交付自检：校验文件存在性、图片路径、编号闭环与状态标注一致性。"""
import io
import os
import re
import sys

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))   # 交付目录根（tools/ 的上一级）

MD_FILES = []
for root, dirs, files in os.walk(BASE):
    for f in files:
        if f.lower().endswith(".md"):
            MD_FILES.append(os.path.join(root, f))

report = []
problems = []

def rel(p):
    return os.path.relpath(p, BASE)


# ---------- 1. 图片引用校验 ----------
img_refs = []
missing_imgs = []
for md in MD_FILES:
    text = io.open(md, encoding="utf-8").read()
    for m in re.finditer(r"!\[[^\]]*\]\(([^)]+)\)", text):
        target = m.group(1).strip()
        img_refs.append((rel(md), target))
        full = os.path.normpath(os.path.join(os.path.dirname(md), target))
        if not os.path.isfile(full):
            missing_imgs.append((rel(md), target))

report.append(("图片引用总数", len(img_refs)))
report.append(("图片引用缺失数", len(missing_imgs)))
for md, t in missing_imgs:
    problems.append(f"[图片缺失] {md} -> {t}")

# ---------- 2. 反引号中的附件文件路径校验 ----------
# 说明：含通配符（*）的写法属说明性举例，不计入缺失。
path_refs = set()
missing_paths = []
pat = re.compile(r"`((?:4．附件|diagrams)/[^`\s]+?\.(?:puml|png|svg|md|html))`")
for md in MD_FILES:
    text = io.open(md, encoding="utf-8").read()
    for m in pat.finditer(text):
        t = m.group(1)
        if "*" in t:
            continue
        path_refs.add(t)
        if not os.path.isfile(os.path.join(BASE, t)):
            missing_paths.append((rel(md), t))

report.append(("附件路径引用数（去重，不含通配示例）", len(path_refs)))
report.append(("附件路径缺失数", len(missing_paths)))
for md, t in missing_paths:
    problems.append(f"[附件路径缺失] {md} -> {t}")

# ---------- 3. 附件中实际存在的文件清单 ----------
actual = {"puml": [], "png": [], "svg": [], "evidence": [], "walkthrough": [], "prototype": []}
for root, dirs, files in os.walk(os.path.join(BASE, "4．附件")):
    for f in files:
        full = os.path.join(root, f)
        if f.endswith(".puml"):
            actual["puml"].append(f)
        elif f.endswith(".png"):
            actual["png"].append(f)
        elif f.endswith(".svg"):
            actual["svg"].append(f)
        elif root.endswith("evidence"):
            actual["evidence"].append(f)
        elif root.endswith("walkthrough"):
            actual["walkthrough"].append(f)
        elif root.endswith("prototype"):
            actual["prototype"].append(f)

for k, v in actual.items():
    report.append((f"附件 {k} 文件数", len(v)))

# ---------- 4. 编号定义 ↔ 引用闭环校验 ----------
srs = io.open(os.path.join(BASE, "1．需求规格说明书.md"), encoding="utf-8").read()

def defined_ids(prefix, text, pattern=None):
    """收集以 | `ID` 或 | ID 形式出现在表格首列的编号。"""
    if pattern is None:
        pattern = rf"(?m)^\|\s*`?({prefix}-\d+[a-z]?)`?\s*\|"
    return set(re.findall(pattern, text))

checks = [
    ("BR", r"(?m)^\|\s*(BR-\d+)\s*\|"),
    ("AC", r"(?m)^\|\s*(AC-\d+)\s*\|"),
    ("FR", r"(?m)^\|\s*(FR-\d+-\d+)\s*\|"),
    ("UC", r"(?m)^\|\s*(UC-01-\d+)\s*\|"),
    ("EX", r"(?m)^\|\s*(EX-\d+)\s*\|"),
    ("QA", r"(?m)^\|\s*(QA-\d+)\s*\|"),
    ("EV", r"(?m)^\|\s*(EV-\d+)\s*\|"),
    ("SM", r"(?m)^\|\s*(SM-\d+)\s*\|"),
    ("GL", r"(?m)^\|\s*(GL-\d+)\s*\|"),
    ("DD", r"(?m)^\|\s*(DD-\d+)\s*\|"),
    ("IF", r"(?m)^\|\s*(IF-\d+)\s*\|"),
    ("SB", r"(?m)^\|\s*(SB-\d+)\s*\|"),
    ("US", r"(?m)^\|\s*(US-\d+)\s*\|"),
]
report.append(("—— 编号定义数量（主报告）——", ""))
defined = {}
for name, pat_ in checks:
    ids = set(re.findall(pat_, srs))
    defined[name] = ids
    report.append((f"  {name}-* 定义数", len(ids)))

# 状态转换定义（主报告 9.4 表首列）
st_ids = set(re.findall(r"(?m)^\|\s*(S[A-Z]+-01-ST-\d+)\s*\|", srs))
report.append(("  状态转换定义数（ST）", len(st_ids)))

# 引用检查：主报告中出现的 BR-xx / AC-xx 是否都已定义
def refs_of(prefix, text, defined_set, nmax):
    found = set(re.findall(rf"\b({prefix}-\d+(?:-\d+)?)\b", text))
    # 只检查编号数字在合法范围内的（排除示例编号）
    out = sorted(x for x in found if x not in defined_set)
    return out

# 有意引用的编号（非缺陷）：
#  - FR-01～FR-11 为"功能需求组"标题编号（组标题，非条目编号）
#  - UC-01 为用例总览图编号；UC-01-25 为 EV-01 中设想的未来用例
INTENTIONAL = {"FR": {"FR-01", "FR-02", "FR-03", "FR-04", "FR-05", "FR-06",
                      "FR-07", "FR-08", "FR-09", "FR-10", "FR-11"},
               "UC": {"UC-01", "UC-01-25"}}
report.append(("—— 引用但未定义的编号（已排除有意引用）——", ""))
for name, _ in checks:
    undef = [x for x in refs_of(name, srs, defined[name], 0)
             if x not in INTENTIONAL.get(name, set())]
    report.append((f"  {name}", ", ".join(undef) if undef else "无"))
    if undef:
        problems.append(f"[编号未定义] {name}: {', '.join(undef)}")

# 三个报告之间 BR 编号一致性
rep_a = io.open(os.path.join(BASE, "2．需求分析质量验证报告.md"), encoding="utf-8").read()
rep_b = io.open(os.path.join(BASE, "3．AI智能体使用验证报告.md"), encoding="utf-8").read()
for label, text in (("材料A", rep_a), ("材料B", rep_b)):
    refs = set(re.findall(r"\bBR-(\d+)\b", text))
    known = {i.split("-")[1] for i in defined["BR"]}
    unknown = sorted(refs - known)
    # BR-20 在材料B中有意出现：用于记录"AI 自造规则 BR-20 已被删除"这一核查事实
    note = ""
    if label == "材料B" and unknown == ["20"]:
        note = "（仅为 BR-20，材料B中有意引用：记录 AI 自造规则已被删除，非缺陷）"
    report.append((f"{label} 中引用但主报告未定义的 BR 编号",
                   (", ".join(unknown) if unknown else "无") + note))

# ---------- 5. 待确认项与确认标注一致性 ----------
candidate = ["BR-02", "BR-09", "BR-10", "BR-15", "BR-19"]
report.append(("—— 候选规则在材料中的标注检查 ——", ""))
for c in candidate:
    in_srs = "待确认" in srs and c in srs
    # 检查主报告 8.1 行内是否含"待确认"
    row = re.search(rf"(?m)^\| {c}\s*\|.*$", srs)
    ok = bool(row and "待确认" in row.group(0))
    report.append((f"  {c} 在 8.1 行内含'待确认'", "是" if ok else "否"))
    if not ok:
        problems.append(f"[标注缺失] {c} 在主报告 8.1 表中未标注待确认")

# ---------- 6. 教学模拟标注检查 ----------
sim_count = srs.count("教学模拟") + rep_a.count("教学模拟") + rep_b.count("教学模拟")
report.append(("'教学模拟' 出现总次数（三份报告）", sim_count))
if sim_count == 0:
    problems.append("[标注缺失] 未发现'教学模拟'标注")

# ---------- 7. 图表编号唯一性（主报告 15.1 表） ----------
# 仅在 15.1 图模型清单表的范围内统计，避免误统计 9.4 状态转换表中的状态图列。
sec = srs.split("### 15.1 图模型清单")[1].split("### 15.2")[0] if "### 15.1 图模型清单" in srs else srs
fig_ids = re.findall(r"(?m)^\|\s*(GT-01|CD-01|UC-01|UC-01-[A-D]|AD-0\d|DCD-01|SM[A-Z]+-01|SD-01|TM-01)\s*\|", sec)
dup = {x for x in fig_ids if fig_ids.count(x) > 1}
report.append(("图模型编号（15.1 清单表）数", len(fig_ids)))
report.append(("图模型编号重复项", ", ".join(sorted(dup)) if dup else "无"))
if dup:
    problems.append(f"[编号重复] {sorted(dup)}")

# 15.1 清单中的图编号应都有对应 PNG 文件
png_dir = os.path.join(BASE, "4．附件", "diagrams", "png")
missing_png = []
for m in re.finditer(r"`(?:4．附件/)?diagrams/(?:png|svg)/([^`]+?)\.(png|svg)`", srs):
    fn = m.group(1) + "." + m.group(2)
    if not os.path.isfile(os.path.join(png_dir if m.group(2) == "png" else os.path.join(BASE, "4．附件", "diagrams", "svg"), fn)):
        missing_png.append(fn)
report.append(("主报告引用的图文件名缺失数", len(missing_png)))
for fn in missing_png:
    problems.append(f"[图文件名缺失] {fn}")

# ---------- 输出 ----------
lines = ["# 材料清单与自检记录", "",
         "> 本文件由自动自检脚本生成，用于交付前核验文件完整性、编号闭环与标注一致性。", "",
         "## 一、自检结果汇总", "",
         "| 检查项 | 结果 |", "|---|---|"]
for k, v in report:
    if v == "" and k.startswith("——"):
        lines.append(f"| **{k.strip('— ')}** |  |")
    else:
        lines.append(f"| {k} | {v} |")

lines += ["", "## 二、发现的问题", ""]
if problems:
    lines += [f"{i+1}. {p}" for i, p in enumerate(problems)]
else:
    lines.append("未发现阻塞性问题（图片引用、附件路径、候选规则标注、图编号唯一性均通过）。")

lines += ["", "## 三、交付文件清单", "",
          f"- Markdown 文档：{len(MD_FILES)} 份",
          f"- 图模型源文件（.puml）：{len(actual['puml'])} 个",
          f"- 图模型 PNG：{len(actual['png'])} 个",
          f"- 图模型 SVG：{len(actual['svg'])} 个",
          f"- 证据材料：{len(actual['evidence'])} 份",
          f"- 走查记录：{len(actual['walkthrough'])} 份",
          f"- 原型及截图：{len(actual['prototype'])} 项", "",
          "## 四、提交前核对项", "",
          "以下内容请在提交前核对；已填写的确认与正文一致，未开展的如实注明：", "",
          "| 位置 | 核对内容 |", "|---|---|",
          "| 三份报告的开头信息 | 小组编号、班级、成员姓名与学号、提交日期 |",
          "| `1．需求规格说明书.md` 0.5 版本记录 | 各版本日期、修订人、复核人 |",
          "| `2．需求分析质量验证报告.md` A.2.1 / A.5.1 / A.6.1 / A.7 / A.8 | 讨论记录日期、走查日期、走查者、复核日期 |",
          "| `3．AI智能体使用验证报告.md` B.1 / B.2 | 报告日期、各任务日期 |",
          "| `4．附件/evidence/` 各确认记录 | 参与学生姓名、日期 |",
          "| `4．附件/walkthrough/` 走查记录 | 走查者姓名、日期 |", "",
          "## 五、导出建议", "",
          "1. 使用支持 Markdown + 相对路径图片的导出工具（Typora / VS Code Markdown PDF / Pandoc）生成 PDF。",
          "2. 导出前确认主报告引用的 `4．附件/diagrams/png/*.png` 均可访问。",
          "3. 保留 Markdown 源文件与 PDF，二者内容须与本次提交最终版本一致。"]

out = os.path.join(BASE, "材料清单与自检记录.md")
io.open(out, "w", encoding="utf-8").write("\n".join(lines) + "\n")

print("=== 自检结果 ===")
for k, v in report:
    print(f"{k}: {v}")
print()
print("问题数:", len(problems))
for p in problems:
    print(" -", p)
print()
print("已写出:", out)
