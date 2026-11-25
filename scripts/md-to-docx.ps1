# 把评价单 md 转成 docx，版式照组员提交的《丙-高质量编码评价能力课堂实践v2.docx》
# 用法：.\scripts\md-to-docx.ps1 -Source "docs\xxx.md" -Target "docs\xxx.docx"
#
# 从她那份 docx 里读出的实际参数：
#   页面      A4 11906x16838，上/下 1417，左/右 1474，docGrid linePitch 360
#   标题      黑体 加粗 18pt(sz36)  居中  段后 280
#   信息行    宋体 加粗 11pt(sz22)  段后 80  行距 288 auto
#   代码清单  宋体 不加粗 11pt(sz22) 段后 40 行距 288 auto
#   小标题    黑体 加粗 14pt(sz28)  段前 280 段后 120 行距 336
#   附录A     黑体 加粗 14pt  另起一页 段前 320
#   附录B     黑体 加粗 14pt  段前 320
#   正文      宋体 加粗 11pt  段前 0 段后 120 行距 360 首行缩进 442(2字符)
#   代码行    宋体 不加粗 10pt(sz20) 段前0 段后0 行距 240 左缩进 0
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

function Para([string]$text, [string]$kind)
{
    switch ($kind)
    {
        'title'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="黑体" w:hAnsi="黑体" w:eastAsia="黑体"/><w:b/><w:sz w:val="36"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:after="280"/><w:jc w:val="center"/></w:pPr>'
        }
        'info'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="宋体" w:hAnsi="宋体" w:eastAsia="宋体"/><w:b/><w:sz w:val="22"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:after="80" w:line="288" w:lineRule="auto"/></w:pPr>'
        }
        'path'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="宋体" w:hAnsi="宋体" w:eastAsia="宋体"/><w:b w:val="0"/><w:sz w:val="22"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:after="40" w:line="288" w:lineRule="auto"/></w:pPr>'
        }
        'head'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="黑体" w:hAnsi="黑体" w:eastAsia="黑体"/><w:b/><w:sz w:val="28"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:before="280" w:after="120" w:line="336" w:lineRule="auto"/></w:pPr>'
        }
        'appendixA'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="黑体" w:hAnsi="黑体" w:eastAsia="黑体"/><w:b/><w:sz w:val="28"/></w:rPr>'
            $pPr = '<w:pPr><w:pageBreakBefore/><w:spacing w:before="320"/></w:pPr>'
        }
        'appendixB'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="黑体" w:hAnsi="黑体" w:eastAsia="黑体"/><w:b/><w:sz w:val="28"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:before="320"/></w:pPr>'
        }
        'code'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="宋体" w:hAnsi="宋体" w:eastAsia="宋体"/><w:b w:val="0"/><w:sz w:val="20"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:before="0" w:after="0" w:line="240" w:lineRule="auto"/><w:ind w:left="0"/></w:pPr>'
        }
        default
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="宋体" w:hAnsi="宋体" w:eastAsia="宋体"/><w:b/><w:sz w:val="22"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:before="0" w:after="120" w:line="360" w:lineRule="auto"/><w:ind w:firstLine="442" w:firstLineChars="200"/></w:pPr>'
        }
    }
    return "<w:p>$pPr<w:r>$rPr<w:t xml:space=""preserve"">$(Esc $text)</w:t></w:r></w:p>"
}

# 四个一级标题用精确文本判断，避免把"1. 缺通知……"这种正文条目误判成标题
$headTexts = @('1. 这段代码如何执行？', '2. 我选择检查的质量要求是什么？', '3. 我的判断是什么？', '4. 如何验证？')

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

    if ($headTexts -contains $line.Trim())
    {
        $paras.Add((Para $line 'head'))
        continue
    }

    if ($line -match '^附录\s*A') { $paras.Add((Para $line 'appendixA')); continue }
    if ($line -match '^附录\s*B') { $paras.Add((Para $line 'appendixB')); continue }

    if ($line -match '^姓名/学号' -or $line -match '^代码基线与检查对象' -or $line -match '^我的测试分支' -or $line -match '^需求依据')
    {
        $paras.Add((Para $line 'info'))
        continue
    }

    if ($line -match '^backend/src/')
    {
        $paras.Add((Para $line 'path'))
        continue
    }

    if ($line -match '^\d+:\s')
    {
        $paras.Add((Para $line 'code'))
        continue
    }

    $paras.Add((Para $line 'body'))
}

$body = ($paras -join '')
$sectPr = '<w:sectPr><w:pgSz w:w="11906" w:h="16838"/>' +
'<w:pgMar w:top="1417" w:right="1474" w:bottom="1417" w:left="1474" w:header="720" w:footer="720" w:gutter="0"/>' +
'<w:cols w:space="720" w:num="1"/><w:docGrid w:linePitch="360" w:charSpace="0"/></w:sectPr>'

$docXml = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">' +
"<w:body>$body$sectPr</w:body></w:document>"

$styles = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">' +
'<w:docDefaults><w:rPrDefault><w:rPr>' +
'<w:rFonts w:ascii="宋体" w:hAnsi="宋体" w:eastAsia="宋体" w:cs="Times New Roman"/>' +
'<w:sz w:val="22"/><w:szCs w:val="22"/></w:rPr></w:rPrDefault>' +
'<w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="360" w:lineRule="auto"/></w:pPr></w:pPrDefault>' +
'</w:docDefaults></w:styles>'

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
