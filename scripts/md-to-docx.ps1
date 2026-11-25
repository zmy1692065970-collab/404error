# 把评价单 md 转成 docx（Word 文档），格式对齐组员提交的那份
# 用法：.\scripts\md-to-docx.ps1 -Source "docs\陈贝贝-高质量编码评价能力课堂实践.md" -Target "docs\陈贝贝-高质量编码评价能力课堂实践.docx"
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

# ---------- 文本转义 ----------
function Esc([string]$s)
{
    $s = $s -replace '&', '&amp;'
    $s = $s -replace '<', '&lt;'
    $s = $s -replace '>', '&gt;'
    return $s
}

# ---------- 生成段落 XML ----------
# $kind: title | head | code | body | info
function Para([string]$text, [string]$kind)
{
    $rPr = ''
    $pPr = ''
    switch ($kind)
    {
        'title'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Times New Roman" w:eastAsia="黑体" w:hAnsi="Times New Roman"/><w:b/><w:sz w:val="32"/><w:szCs w:val="32"/></w:rPr>'
            $pPr = '<w:pPr><w:jc w:val="center"/><w:spacing w:before="120" w:after="240"/></w:pPr>'
        }
        'head'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Times New Roman" w:eastAsia="黑体" w:hAnsi="Times New Roman"/><w:b/><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:before="180" w:after="80"/></w:pPr>'
        }
        'code'
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Consolas" w:eastAsia="宋体" w:hAnsi="Consolas"/><w:sz w:val="18"/><w:szCs w:val="18"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:before="0" w:after="0"/><w:ind w:left="420"/></w:pPr>'
        }
        default
        {
            $rPr = '<w:rPr><w:rFonts w:ascii="Times New Roman" w:eastAsia="宋体" w:hAnsi="Times New Roman"/><w:sz w:val="21"/><w:szCs w:val="21"/></w:rPr>'
            $pPr = '<w:pPr><w:spacing w:after="80" w:line="300" w:lineRule="auto"/><w:ind w:firstLine="420"/></w:pPr>'
        }
    }
    return "<w:p>$pPr<w:r>$rPr<w:t xml:space=""preserve"">$(Esc $text)</w:t></w:r></w:p>"
}

# ---------- 逐行分类 ----------
$lines = [IO.File]::ReadAllLines($srcPath, [Text.UTF8Encoding]::new($false))
$paras = New-Object System.Collections.Generic.List[string]
$isFirstContent = $true
$inCode = $false

foreach ($raw in $lines)
{
    $line = $raw.TrimEnd()
    if ($line.Trim() -eq '')
    {
        $inCode = $false
        continue
    }

    # 代码区：以 "backend/src" 开头，或形如 "26:     xxx"
    if ($line -match '^backend/src/' -or $line -match '^\d+:\s')
    {
        $inCode = $true
        $paras.Add((Para $line 'code'))
        continue
    }

    if ($isFirstContent)
    {
        $paras.Add((Para $line 'title'))
        $isFirstContent = $false
        continue
    }

    if ($line -match '^(1\.|2\.|3\.|4\.)\s' -or $line -match '^附录\s*[AB]')
    {
        $paras.Add((Para $line 'head'))
        continue
    }

    $paras.Add((Para $line 'body'))
}

$body = ($paras -join '')
$sectPr = '<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="851" w:footer="992" w:gutter="0"/></w:sectPr>'

$docXml = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">' +
"<w:body>$body$sectPr</w:body></w:document>"

[IO.File]::WriteAllText((Join-Path $build 'word\document.xml'), $docXml, [Text.UTF8Encoding]::new($false))

$contentTypes = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">' +
'<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>' +
'<Default Extension="xml" ContentType="application/xml"/>' +
'<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>' +
'</Types>'
[IO.File]::WriteAllText((Join-Path $build '[Content_Types].xml'), $contentTypes, [Text.UTF8Encoding]::new($false))

$rels = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
'<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>' +
'</Relationships>'
[IO.File]::WriteAllText((Join-Path $build '_rels\.rels'), $rels, [Text.UTF8Encoding]::new($false))

$docRels = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
'<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"></Relationships>'
[IO.File]::WriteAllText((Join-Path $build 'word\_rels\document.xml.rels'), $docRels, [Text.UTF8Encoding]::new($false))

# ---------- 打包 ----------
if (Test-Path $outPath) { Remove-Item $outPath -Force }
[System.IO.Compression.ZipFile]::CreateFromDirectory($build, $outPath, [System.IO.Compression.CompressionLevel]::Optimal, $false)
Remove-Item $build -Recurse -Force

Write-Host "已生成: $outPath"
Write-Host ("大小: {0:N0} 字节" -f (Get-Item $outPath).Length)
