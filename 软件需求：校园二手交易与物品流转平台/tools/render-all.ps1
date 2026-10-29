# 一键重新生成全部图模型（PNG + SVG）
#
# 用法（在交付目录根下执行）：
#   powershell -ExecutionPolicy Bypass -File .\tools\render-all.ps1
#
# 依赖：Java 17+（用于运行 PlantUML）、tools/ 目录下已随包提供的 plantuml.jar 与 Graphviz

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot          # 交付目录根
$src  = Join-Path $root "4．附件\diagrams\src"
$png  = Join-Path $root "4．附件\diagrams\png"
$svg  = Join-Path $root "4．附件\diagrams\svg"
$jar  = Join-Path $PSScriptRoot "plantuml.jar"
$dot  = Join-Path $PSScriptRoot "graphviz\Graphviz-16.1.0-win64\bin\dot.exe"

if (-not (Test-Path $jar))  { throw "未找到 plantuml.jar：$jar" }
if (-not (Test-Path $dot))  { throw "未找到 dot.exe（Graphviz 布局引擎）：$dot" }

$env:GRAPHVIZ_DOT = $dot
New-Item -ItemType Directory -Force -Path $png, $svg | Out-Null

$files = Get-ChildItem $src -Filter "*.puml" | Where-Object { $_.Name -notlike "_*" }
Write-Host "共 $($files.Count) 个 PlantUML 源文件"

foreach ($f in $files) {
    # -DPLANTUML_LIMIT_SIZE 提高单图尺寸上限，避免宽图被裁切
    & java -DPLANTUML_LIMIT_SIZE=16384 -jar $jar -charset UTF-8 -tpng -o $png $f.FullName | Out-Null
    & java -DPLANTUML_LIMIT_SIZE=16384 -jar $jar -charset UTF-8 -tsvg -o $svg $f.FullName | Out-Null
    if ($LASTEXITCODE -ne 0) { Write-Host "FAIL $($f.Name)" } else { Write-Host "ok   $($f.Name)" }
}

Write-Host ""
Write-Host "PNG：" (Get-ChildItem $png -Filter "*.png").Count " 个"
Write-Host "SVG：" (Get-ChildItem $svg -Filter "*.svg").Count " 个"
