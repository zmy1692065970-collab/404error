# 把评价单 md 转成 docx（Word 文档），并排好中文文档的版式
# 用法：.\scripts\md-to-docx.ps1 -Source "docs\xxx.md" -Target "docs\xxx.docx"
param(
    [Parameter(Mandatory = $true)][string]$Source,
    [Parameter(Mandatory = $true)][string]$Target
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$srcPath = (Resolve-Path $Source).Path
$outPath = Join-Path (Get-Location) $Target
$build = Join-Path (Get-Location) '.docx-build'
if (Test-Path $build) { Remove-Item $build -Recurse -Force }
New-Item -ItemType Directory -Force -Path (Join-Path $build '_rels') | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $build 'word\_rels') | Out-Null

function Esc([string]$s)
{
    $s = $s -replace '&', '&amp;'
    $s = $s -replace '<', '&lt;'
    $s = $s -replace '>', '&gt;'
    return $s
}

# 字号（半磅）：小四=24, 五号=21, 小五=18, 三号=32, 四号=28
# 缩进：首行缩进两字符 = 2 * 字号(pt) * 20 twips；五号10.5pt -> 420
function Para([string]$text, [string]$kind)
{
    $rPr = ''
    $pPr = ''
    switch ($kind)
    {
        'title'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Times New Roman" w:eastAsia="黑体" w:hAnsi="Times New Roman"/><w:b/><w:sz w:val="36"/><w:szCs w:val="36"/></w:rPr>'
            $pPr = '<w:pPr><w:jc w:val="center"/><w:spacing w:before="0" w:after="360" w:line="300" w:lineRule="auto"/></w:pPr>'
        }
        'info'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Times New Roman" w:eastAsia="宋体" w:hAnsi="Times New Roman"/><w:sz w:val="21"/><w:szCs w:val="21"/></w:rPr>'
            $pPr = '<w:pPr><w:jc w:val="both"/><w:spacing w:before="0" w:after="60" w:line="300" w:lineRule="auto"/></w:pPr>'
        }
        'head'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Times New Roman" w:eastAsia="黑体" w:hAnsi="Times New Roman"/><w:b/><w:sz w:val="28"/><w:szCs w:val="28"/></w:rPr>'
            $pPr = '<w:pPr><w:jc w:val="left"/><w:spacing w:before="300" w:after="120" w:line="300" w:lineRule="auto"/><w:outlineLvl w:val="0"/></w:pPr>'
        }
        'codelabel'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Times New Roman" w:eastAsia="宋体" w:hAnsi="Times New Roman"/><w:b/><w:sz w:val="21"/><w:szCs w:val="21"/></w:rPr>'
            $pPr = '<w:pPr><w:jc w:val="left"/><w:spacing w:before="180" w:after="40" w:line="280" w:lineRule="auto"/></w:pPr>'
        }
        'code'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Consolas" w:eastAsia="宋体" w:hAnsi="Consolas"/><w:sz w:val="18"/><w:szCs w:val="18"/></w:rPr>'
            $pPr = '<w:pPr><w:jc w:val="left"/><w:spacing w:before="0" w:after="0" w:line="240" w:lineRule="auto"/><w:ind w:left="420" w:right="0" w:firstLine="0"/></w:pPr>'
        }
        default
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Times New Roman" w:eastAsia="宋体" w:hAnsi="Times New Roman"/><w:sz w:val="21"/><w:szCs w:val="21"/></w:rPr>'
            $pPr = '<w:pPr><w:jc w:val="both"/><w:spacing w:before="0" w:after="80" w:line="300" w:lineRule="auto"/><w:ind w:firstLine="420"/></w:pPr>'
        }
    }
    return "<w:p>$pPr<w:r>$rPr<w:t xml:space=""preserve"">$(Esc $text)</w:t></w:r></w:p>"
}

$lines = [IO.File]::ReadAllLines($srcPath, [Text.UTF8Encoding]::new($false))
$paras = New-Object System.Collections.Generic.List[string]
$isFirstContent = $true

foreach ($raw in $lines)
{
    $line = $raw.TrimEnd()
    if ($line.Trim() -eq '') { continue }

    if ($isFirstContent)
    {
        $paras.Add((Para $line 'title'))
        $isFirstContent = $false
        continue
    }

    # 顶部信息块：姓名/学号、代码基线、分支、代码位置清单
    if ($line -match '^姓名/学号' -or $line -match '^代码基线与检查对象' -or $line -match '^我的测试分支' -or $line -match '^需求依据')
    {
        $paras.Add((Para $line 'info'))
        continue
    }

    # 一级标题
    if ($line -match '^(1\.|2\.|3\.|4\.)\s' -or $line -match '^附录\s*[AB]')
    {
        $paras.Add((Para $line 'head'))
        continue
    }

    # 代码清单里每个文件的说明行
    if ($line -match '^backend/src/')
    {
        $paras.Add((Para $line 'codelabel'))
        continue
    }

    # 代码正文行：形如 "26:     @Transactional"
    if ($line -match '^\d+:\s')
    {
        $paras.Add((Para $line 'code'))
        continue
    }

    $paras.Add((Para $line 'body'))
}

$body = ($paras -join '')
$sectPr = '<w:sectPr><w:pgSz w:w="11906" w:h="16838"/>' +
'<w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="851" w:footer="992" w:gutter="0"/>' +
'<w:docGrid w:linePitch="312"/></w:sectPr>'

# 默认字体：正文宋体五号
$docDefaults = '<w:docDefaults><w:rPrDefault><w:rPr>' +
'<w:rFonts w:ascii="Times New Roman" w:eastAsia="宋体" w:hAnsi="Times New Roman" w:cs="Times New Roman"/>' +
'<w:sz w:val="21"/><w:szCs w:val="21"/></w:rPr></w:rPrDefault>' +
'<w:pPrDefault><w:pPr><w:spacing w:line="300" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>'

$styles = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">' +
$docDefaults + '</w:styles>'

$docXml = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">' +
"<w:body>$body$sectPr</w:body></w:document>"

[IO.File]::WriteAllText((Join-Path $build 'word\document.xml'), $docXml, [Text.UTF8Encoding]::new($false))
[IO.File]::WriteAllText((Join-Path $build 'word\styles.xml'), $styles, [Text.UTF8Encoding]::new($false))

$contentTypes = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">' +
'<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>' +
'<Default Extension="xml" ContentType="application/xml"/>' +
'<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>' +
'<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>' +
'</Types>'
[IO.File]::WriteAllText((Join-Path $build '[Content_Types].xml'), $contentTypes, [Text.UTF8Encoding]::new($false))

$rels = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
'<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>' +
'</Relationships>'
[IO.File]::WriteAllText((Join-Path $build '_rels\.rels'), $rels, [Text.UTF8Encoding]::new($false))

$docRels = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
'<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>' +
'</Relationships>'
[IO.File]::WriteAllText((Join-Path $build 'word\_rels\document.xml.rels'), $docRels, [Text.UTF8Encoding]::new($false))

if (Test-Path $outPath) { Remove-Item $outPath -Force }
[System.IO.Compression.ZipFile]::CreateFromDirectory($build, $outPath, [System.IO.Compression.CompressionLevel]::Optimal, $false)
Remove-Item $build -Recurse -Force

Write-Host "已生成: $outPath"
Write-Host ("大小: {0:N0} 字节" -f (Get-Item $outPath).Length)
