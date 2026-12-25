#!/usr/bin/env python3
"""
Lists Material Symbols names used *as icons* in Kotlin sources but missing from the bundled font subset.

Only string literals in icon positions are considered, so ordinary words ("width", "notes") that happen to be icon names
are never reported:
  - first argument of BlIcon / BlIconButton / BlActionTile / BlEmptyState / BlResultState / FeatureTile / BlNavRow(icon=)
  - named arguments icon = / leadingIcon = / trailingIcon = / icon: String = default
  - Triple("icon", "Label", route) quick-action tables
  - the icon column of ExpenseCategory and ReportKind enum entries
  - `-> "name"` branches inside functions whose name contains "icon" (e.g. iconFor)
Exit code 1 when something is missing.  Also prints entries of scripts/icons_extra.txt that nothing uses (--unused).
"""
import os, re, sys, glob
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
os.chdir(root)
CALLS = r'(?:BlIcon|BlIconButton|BlActionTile|BlEmptyState|BlResultState|FeatureTile)\(\s*"([a-z0-9_]+)"'
NAMED = r'\b(?:icon|leadingIcon|trailingIcon)\s*[:=]\s*(?:String\s*=\s*)?"([a-z0-9_]+)"'
TRIPLE = r'Triple\(\s*"([a-z0-9_]+)"\s*,\s*"'
used = set()
for f in glob.glob("**/src/main/**/*.kt", recursive=True):
    text = open(f, encoding="utf-8").read()
    for p in (CALLS, NAMED, TRIPLE):
        used.update(re.findall(p, text))
    if f.endswith("Enums.kt"):  # ExpenseCategory(label, icon) — only that enum's block, not PricingMethod(label, unitHint)
        block = re.search(r'enum class ExpenseCategory.*?\n\}', text, re.S)
        if block: used.update(re.findall(r'[A-Z_]+\("[^"]*",\s*"([a-z0-9_]+)"\)', block.group(0)))
    if f.endswith("ReportRepository.kt"):  # ReportKind(key, title, icon, description)
        used.update(re.findall(r'^\s+[A-Z_]+\("[a-z_]+",\s*"[^"]*",\s*"([a-z0-9_]+)"', text, re.M))
    for fn in re.finditer(r'fun\s+\w*[iI]con\w*\([^)]*\)[^{=]*(?:=\s*when|\{)(.*?)(?:\n\}|\n    \})', text, re.S):
        used.update(re.findall(r'->\s*"([a-z0-9_]+)"', fn.group(1)))
have = set(re.findall(r'"([a-z0-9_]+)" to', open("core/designsystem/src/main/kotlin/com/buildledger/core/designsystem/MaterialSymbolsMap.kt").read()))
missing = sorted(used - have)
if "--unused" in sys.argv:
    extras = [l.strip() for l in open("scripts/icons_extra.txt") if l.strip() and not l.startswith("#")]
    seed = {l.split()[0] for l in open("scripts/icon_codepoints.txt") if l.strip()}
    print("\n".join(sorted(set(extras) - used - seed)))
    sys.exit(0)
print("\n".join(missing))
sys.exit(1 if missing else 0)
