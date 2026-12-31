$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
Add-Type -AssemblyName System.Windows.Forms
[Windows.Forms.Application]::EnableVisualStyles()
$form=[Windows.Forms.Form]::new()
$form.Text='Vee • ElevenLabs'
$form.ClientSize=[Drawing.Size]::new(540,330)
$form.Font=[Drawing.Font]::new('Segoe UI',11)
$form.StartPosition='CenterScreen'
function Add-VoiceControl($item,$top,$text,$height=32){
    $item.SetBounds(20,$top,500,$height)
    $item.Text=$text
    $form.Controls.Add($item)
}
$api=[Windows.Forms.TextBox]::new()
$voice=[Windows.Forms.TextBox]::new()
foreach($box in @($api,$voice)){$box.UseSystemPasswordChar=$true}
Add-VoiceControl ([Windows.Forms.Label]::new()) 12 'ElevenLabs API Key • Text to Speech'
Add-VoiceControl $api 43 ''
Add-VoiceControl ([Windows.Forms.Label]::new()) 86 'Voice ID'
Add-VoiceControl $voice 117 ''
$button=[Windows.Forms.Button]::new()
Add-VoiceControl $button 168 'حفظ على خادم Vee فقط' 44
$status=[Windows.Forms.Label]::new()
Add-VoiceControl $status 226 'القيم بتترفع إلى Cloudflare Secrets من غير تغيير رمز الربط أو المفاتيح التانية. مفيش طلب صوت مدفوع هنا.' 90
$button.Add_Click({
    if($api.Text.Trim() -notmatch '^[A-Za-z0-9_-]{20,250}$' -or $voice.Text.Trim() -notmatch '^[a-zA-Z0-9_-]{10,80}$' -or $voice.Text.Trim() -eq $api.Text.Trim()){
        $status.Text='راجع المفتاح ومعرّف الصوت.';return
    }
    $button.Enabled=$false
    $status.Text='جاري الحفظ…'
    $form.Refresh()
    try{
        $env:WRANGLER_SEND_METRICS='false'
        $env:WRANGLER_LOG='error'
        $env:WRANGLER_LOG_SANITIZE='true'
        $env:CLOUDFLARE_ACCOUNT_ID='2a2a87d9a59670be366ca71ca75b376a'
        @{ELEVENLABS_API_KEY=$api.Text.Trim();ELEVENLABS_VOICE_ID=$voice.Text.Trim()} | ConvertTo-Json -Compress | & .\node_modules\.bin\wrangler.cmd secret bulk --name vee-personal-bebo-7d92 *> $null
        if($LASTEXITCODE -ne 0){throw 'setup'}
        $api.Clear();$voice.Clear()
        $status.Text='اتحفظت القيم. تقدر تقفل النافذة. اختبار الصوت منفصل.'
    }catch{$button.Enabled=$true;$status.Text='تعذّر الحفظ، راجع اتصال Wrangler وحاول تاني.'}
})
[void]$form.ShowDialog()
$form.Dispose()
