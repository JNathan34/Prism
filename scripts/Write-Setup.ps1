#Requires -Version 7.2
# SPDX-License-Identifier: AGPL-3.0-only
<# Render the Android setup notes, test screenshots and local synthesis samples into one portable page. #>
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$root = Split-Path -Path $PSScriptRoot -Parent
$build = Get-Content -LiteralPath (Join-Path $root 'app/build.gradle.kts') -Raw
$version = [regex]::Match($build, 'versionName\s*=\s*"(\d+\.\d+\.\d+)"').Groups[1].Value
if (-not $version) { throw 'Cannot find Prism version in the Android project.' }
$out = Join-Path $root 'build/release'
[void][IO.Directory]::CreateDirectory($out)
$guide = Join-Path $out "Prism-$version-Setup.html"

function Get-InlineAsset([string]$Path) {
    $source = Join-Path $root $Path
    if (-not (Test-Path -LiteralPath $source -PathType Leaf)) {
        throw "Missing $source. Run scripts/Test-Wake.ps1 to generate voice previews."
    }
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($source))
}

function Get-PrismFigure([string]$Name, [string]$Label) {
    $data = Get-InlineAsset "docs/images/$Name.png"
    $alt = [Net.WebUtility]::HtmlEncode($Label)
    '<figure><img width="824" height="1784" src="data:image/png;base64,' + $data +
        '" alt="' + $alt + '"><figcaption>' + $alt + '</figcaption></figure>'
}

$voices = [ordered]@{
    Iris = 'British · Warm'
    Jasper = 'British · Calm'
    June = 'American · Bright'
    Hazel = 'American · Relaxed'
    Ellis = 'American · Deep'
    Max = 'American · Upbeat'
}
$samples = foreach ($v in $voices.Keys) {
    $wav = Get-InlineAsset "app/build/voice-samples/Prism-$v.wav"
    '<section class="voice"><strong>' + $v + '</strong><span>' + $voices[$v] + '</span>' +
        '<audio aria-label="Preview ' + $v + '" controls preload="none" src="data:audio/wav;base64,' +
        $wav + '">Use “Test my voice” on the glasses to hear ' + $v + '.</audio></section>'
}
$body = (ConvertFrom-Markdown -Path (Join-Path $root 'docs/SETUP.md')).Html
$body = $body.Substring($body.IndexOf('</h1>') + 5)
function Add-PrismSection([string]$Content, [string]$Heading, [string]$Before) {
    $index = $Content.IndexOf('<h2 id="' + $Heading + '"')
    if ($index -lt 0) { throw "Missing section $Heading" }
    $Content.Insert($index, $Before)
}

$heroShots = (Get-PrismFigure 'home-light' 'Light') + (Get-PrismFigure 'home-dark' 'Dark')
$setup = (Get-PrismFigure 'pairing' 'Set up glasses') + (Get-PrismFigure 'transfer' 'Choose a local backup')
$google = (Get-PrismFigure 'assistant' 'Open Assistant') + (Get-PrismFigure 'gemini' 'Connect Gemini')
$wake = (Get-PrismFigure 'wake' 'Check the last wake') + (Get-PrismFigure 'wake-training' 'Teach a new phrase')
$access = (Get-PrismFigure 'settings' 'Open Settings') + (Get-PrismFigure 'permissions' 'Enable Auto-reconnect')
$camera = (Get-PrismFigure 'vision' 'Visual questions') + (Get-PrismFigure 'voice' 'Voice and speed')
$personal = (Get-PrismFigure 'notifications' 'Battery and quick buttons') + (Get-PrismFigure 'appearance' 'Theme and finish')
$body = Add-PrismSection $body 'connect-gemini' ('<div class="shots">' + $setup + '</div>')
$body = Add-PrismSection $body 'use-hey-jarvis' ('<div class="shots">' + $google + '</div>')
$body = Add-PrismSection $body 'keep-it-hands-free' ('<div class="shots">' + $wake + '</div>')
$body = Add-PrismSection $body 'ask-about-your-view' ('<div class="shots">' + $access + '</div>')
$body = Add-PrismSection $body 'battery-and-appearance' ('<div class="shots">' + $camera + '</div>' +
    '<h3 id="samples">Listen to the six voices</h3>' +
    '<p>These local previews use the same model as Prism. Each voice says “Hi, I&rsquo;m [name]. I&rsquo;m ready when you are. What shall we do today?” The audio player here uses this browser&rsquo;s playback device. In Prism, replies go to your glasses.</p>' +
    '<div class="samples">' + ($samples -join '') + '</div>')
$body = Add-PrismSection $body 'other-assistants' ('<div class="shots">' + $personal + '</div>')

[xml]$icon = Get-Content -LiteralPath (Join-Path $root 'app/src/main/res/drawable/ic_launcher_foreground.xml') -Raw
$mark = foreach ($line in $icon.vector.group.path) {
    '<path fill="' + $line.fillColor + '" d="' + $line.pathData + '"/>'
}
$template = @'
<!doctype html>
<html lang="en-GB">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="color-scheme" content="dark light">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; media-src data:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'">
<meta name="referrer" content="no-referrer">
<title>Prism __VERSION__ · Setup and voice samples</title>
<style>
:root{color-scheme:dark;--bg:#0a0b10;--ink:#f7f8fc;--body:#c8cbd6;--line:#2b2c36;--ice:#a7caff;--mint:#7ae5c3;--surface:#161820;--soft:#a9aabb}
*{box-sizing:border-box}
html{font:16px/1.58 system-ui,-apple-system,"Segoe UI",sans-serif;scroll-padding-top:1.4rem}
body{margin:0;background:var(--bg);color:var(--body);overflow-wrap:anywhere}
main{max-width:1080px;margin:auto;padding:0 clamp(20px,5vw,60px) 4rem}
header,footer,.title,nav{display:flex;align-items:center;gap:.65rem;flex-wrap:wrap}
header,footer{justify-content:space-between;padding:1.3rem 0;border-bottom:1px solid var(--line);color:var(--soft);font-size:.85rem}
.title{font-size:1.28rem;letter-spacing:-.035em;color:var(--ink);font-weight:650}
svg{width:1.68rem;height:1.68rem}
.hero{display:grid;align-items:center;grid-template-columns:minmax(0,1fr) 42%;gap:6%;padding:clamp(30px,5vw,60px) 0}
.kicker{font-size:.86rem;letter-spacing:.06em;font-weight:600;color:var(--mint)}
h1,h2,h3,strong{color:var(--ink);font-weight:650}
h1,h2,h3{line-height:1.12;letter-spacing:-.04em}
h1{font-size:clamp(2.1rem,5vw,3.25rem);margin:.6rem 0 1.1rem}
h2{font-size:clamp(1.8rem,4vw,2.25rem);border-top:1px solid var(--line);padding-top:2rem;margin:2.6rem 0 1.2rem}
h3{font-size:1.47rem;margin:2rem 0 .8rem}
p{margin:.85rem 0}
a{color:var(--ice);text-underline-offset:.2em}
a:hover,a:focus-visible{color:var(--mint)}
a:focus-visible{outline:2px solid var(--mint);outline-offset:3px}
.steps{list-style:none;counter-reset:setup;padding:0;margin:1.3rem 0}
.steps li{position:relative;padding:0 0 0 2.32rem;margin:0 0 1rem;counter-increment:setup}
.steps li:before{content:counter(setup);display:grid;place-items:center;position:absolute;left:0;top:.1em;border-radius:50%;height:1.66rem;width:1.66rem;color:var(--mint);background:var(--surface);border:1px solid var(--line);font-weight:600;font-size:.85rem}
.samples{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,295px),1fr));gap:.9rem}
.voice{background:var(--surface);border:1px solid var(--line);border-radius:1.3rem;padding:1.1rem;display:grid;grid-template-columns:auto 1fr;align-items:baseline;gap:.85rem}
.voice strong{font-size:1.2rem}
.voice span{color:var(--soft);font-size:.9rem}
audio{grid-column:1/-1;width:100%;max-width:100%;min-width:0}
article .shots{margin:1.6rem auto;max-width:480px}
.shots{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:4%;margin:auto;width:100%;max-width:410px}
figure{margin:0;text-align:center}
figcaption{font-size:.78rem;color:var(--soft);margin-top:.55rem}
img{display:block;width:100%;height:auto;aspect-ratio:824 / 1784;border-radius:1.25rem;box-shadow:0 9px 34px #0003;border:1px solid var(--line)}
.note{border-left:3px solid var(--mint);margin:1.5rem 0 0;padding-left:1rem;font-size:.94rem}
nav{font-size:.91rem;gap:.5rem}
nav a{padding:.63rem 1rem;min-height:44px;border:1px solid var(--line);border-radius:100px;text-decoration:none;background:var(--surface)}
article{max-width:780px;margin:auto}
article li{padding-left:.32rem;margin:0 0 .8rem}
article ol,article ul{padding-left:1.35rem}
li::marker{color:var(--mint);font-weight:600}
table{font-size:.94rem;border-collapse:collapse;margin:1.3rem 0;width:100%}
th,td{text-align:left;vertical-align:top;border-bottom:1px solid var(--line);padding:.92rem .8rem}
th{color:var(--soft);font-weight:600}
td:first-child{color:var(--ink);font-weight:600;width:32%}
footer{border-top:1px solid var(--line);border-bottom:0;margin-top:2.5rem}
@media(max-width:810px){.hero{display:flex;flex-direction:column;gap:2rem;align-items:stretch}.shots{max-width:365px}}
@media(max-width:620px){table,tbody,td,tr{display:block}thead{position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%)}td,td:first-child{padding:.16rem 0;width:100%;border:0}tr{padding:1rem 0;border-bottom:1px solid var(--line)}img{border-radius:1rem}nav{gap:.4rem}nav a{padding:.58rem .78rem}}
@media(prefers-color-scheme:light),print{:root{color-scheme:light;--bg:#fafbfe;--ink:#121421;--body:#343644;--soft:#565b69;--ice:#2055a0;--mint:#006a58;--line:#dddfe8;--surface:#eff2f7}}
@media print{main{padding:0}.hero{display:block}nav,audio{display:none}.shots{max-width:230px;margin-top:1rem}h2,h3{break-after:avoid}tr,figure{break-inside:avoid}a{color:inherit}}
</style>
</head>
<body>
<main id="top">
<header><span class="title"><svg viewBox="0 0 24 24" aria-hidden="true">__MARK__</svg>Prism</span><span>__VERSION__ &nbsp; / &nbsp; Galaxy S24 Ultra</span></header>
<section class="hero">
<div>
<div class="kicker">RAY-BAN META &nbsp; · &nbsp; WAYFARER GEN 2</div>
<h1>Hey Jarvis,<br>what am I looking at?</h1>
<p>Ask your glasses and hear Gemini answer while your phone stays in your pocket.</p>
<ol class="steps">
<li>Open Prism. If needed, <a href="#pair-the-glasses">bring your pairing from Visor</a> and allow Auto-reconnect.</li>
<li>Open <strong>Settings → Assistant</strong> and <a href="#connect-gemini">connect Gemini</a> with your own Google AI Studio key.</li>
<li>Try the phrase your glasses already know. Check <a href="#use-hey-jarvis">Wake phrase</a> before recording a new one.</li>
</ol>
<p class="note"><strong>Already connected?</strong> <a href="#samples">Listen to the voices</a> or <a href="#battery-and-appearance">set up battery status</a>.</p>
</div>
<div class="shots">__HOME__</div>
</section>
<article>
<nav aria-label="Setup topics">
<a href="#pair-the-glasses">Pair glasses</a><a href="#connect-gemini">Gemini</a><a href="#use-hey-jarvis">Hey Jarvis</a><a href="#keep-it-hands-free">Auto-reconnect</a><a href="#ask-about-your-view">Camera</a><a href="#choose-a-voice">Voice samples</a><a href="#battery-and-appearance">Battery and theme</a><a href="#other-assistants">Assistants</a><a href="#whatsapp">WhatsApp</a><a href="#if-something-goes-wrong">Help</a>
</nav>
__BODY__
</article>
<footer><span>Prism __VERSION__ &nbsp; · &nbsp; Android test renders with simulated connection, wake and battery data</span><a href="#top">Back to top ↑</a></footer>
</main>
</body>
</html>
'@
$page = $template.Replace('__VERSION__', $version).Replace('__MARK__', ($mark -join '')).Replace('__HOME__', $heroShots).Replace('__BODY__', $body)
[IO.File]::WriteAllText($guide, $page, [Text.UTF8Encoding]::new($false))
Write-Output $guide
