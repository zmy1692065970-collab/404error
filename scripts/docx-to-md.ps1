# 把最终版 docx 反向生成内容一致的 md（供 GitHub 上阅读）
# 用法：.\scripts\docx-to-md.ps1 -Source "docs\xxx.docx" -Target "docs\xxx.md"
param(
    [Parameter(Mandatory = $true)][string]$Source,
    [Parameter(Mandatory = $true)][string]$Target
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$srcPath = (Resolve-Path $Source).Path
$outPath = Join-Path (Get-Location) $Target
$tmp = Join-Path (Get-Location) '.mdx'
if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
New-Item -ItemType Directory -Force -Path $tmp | Out-Null

Copy-Item $srcPath (Join-Path $tmp 'a.zip') -Force
Expand-Archive (Join-Path $tmp 'a.zip') -DestinationPath (Join-Path $tmp 'x') -Force
$doc = [xml][IO.File]::ReadAllText((Join-Path $tmp 'x\word\document.xml'))
$ns = New-Object System.Xml.XmlNamespaceManager($doc.NameTable)
$ns.AddNamespace('w', 'http://schemas.openxmlformats.org/wordprocessingml/2006/main')

$paras = $doc.SelectNodes('//w:p', $ns) | ForEach-Object {
    ($_.SelectNodes('.//w:t', $ns) | ForEach-Object { $_.InnerText }) -join ''
} | Where-Object { $_.Trim() -ne '' }

$md = New-Object System.Collections.Generic.List[string]
$first = $true
$headTexts = @('1. 这段代码如何执行？', '2. 我选择检查的质量要求是什么？', '3. 我的判断是什么？', '4. 如何验证？')

foreach ($p in $paras)
{
    $t = $p.Trim()

    if ($first) { $md.Add("# $t"); $md.Add(''); $first = $false; continue }

    # 代码正文行
    if ($t -match '^\d+:\s') { $md.Add($t); continue }

    # 文件路径行
    if ($t -match '^backend/src/') { $md.Add($t); $md.Add(''); continue }

    # 一级标题
    if ($headTexts -contains $t) { $md.Add(''); $md.Add("## $t"); $md.Add(''); continue }
    if ($t -match '^附录\s*[AB]') { $md.Add(''); $md.Add("## $t"); $md.Add(''); continue }

    # 二级标题（形如 1.1输入 / 2.3对应代码位置 / 3.4次要问题）
    if ($t -match '^(\d\.\d)(.+)$')
    {
        $num = $Matches[1]
        $name = $Matches[2].Trim()
        $md.Add('')
        $md.Add("### $num $name")
        $md.Add('')
        continue
    }

    # 分点（（1）… 或 · …）
    if ($t -match '^（\d+）' -or $t -match '^·\s*')
    {
        $body = $t -replace '^·\s*', ''
        $md.Add("- $body")
        continue
    }

    # 普通段落
    $md.Add('')
    $md.Add($t)
}

# 收尾：压缩多余空行
$text = ($md -join "`r`n")
$text = [regex]::Replace($text, "(\r?\n){3,}", "`r`n`r`n")
[IO.File]::WriteAllText($outPath, $text.TrimEnd() + "`r`n", [Text.UTF8Encoding]::new($false))

Remove-Item $tmp -Recurse -Force
Write-Host "已生成: $outPath"
Write-Host ("行数: {0}" -f ([IO.File]::ReadAllLines($outPath)).Count)
