$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()
$form=[Windows.Forms.Form]::new()
$form.Text="Vee • إعداد الاتصال الخاص"
$form.ClientSize=[Drawing.Size]::new(610,486)
$form.StartPosition='CenterScreen'
$form.Font=[Drawing.Font]::new('Segoe UI',11)
$form.MaximizeBox=$false
$form.FormBorderStyle='FixedDialog'
function Add-VeeField($control,$y,$height,$text){
    $control.SetBounds(20,$y,570,$height)
    $control.Text=$text
    $form.Controls.Add($control)
}
$title=[Windows.Forms.Label]::new()
$title.RightToLeft='Yes'
Add-VeeField $title 14 58 "أدخل المفاتيح الثلاثة. هتترفع إلى Cloudflare Secrets لخادم Vee فقط. مش هتتحفظ في مشروع الموبايل. إعادة الإعداد بتغيّر رمز الربط القديم."
$names=@('OPENCODE_API_KEY','OPENAI_API_KEY','ANTHROPIC_API_KEY')
$fields=@()
for($i=0;$i -lt 3;$i++){
    Add-VeeField ([Windows.Forms.Label]::new()) (78+$i*70) 24 @('OpenCode Zen / Console','OpenAI Platform (GPT + speech)','Anthropic Console (Claude)')[$i]
    $field=[Windows.Forms.TextBox]::new()
    $field.UseSystemPasswordChar=$true
    Add-VeeField $field (104+$i*70) 32 ''
    $fields+=$field
}
$submit=[Windows.Forms.Button]::new()
Add-VeeField $submit 298 42 "حفظ المفاتيح في Cloudflare وإنشاء رمز الموبايل"
$status=[Windows.Forms.Label]::new()
$status.RightToLeft='Yes'
Add-VeeField $status 352 76 "الميزانية ٢٠ دولار شهريًا. الحفظ مش هيشغّل طلب ذكاء مدفوع. خلي النافذة مفتوحة لحد ما تدخل رمز الربط في تطبيق Vee بنفسك."
$code=[Windows.Forms.TextBox]::new()
$code.ReadOnly=$true
$code.Font=[Drawing.Font]::new('Consolas',14)
$code.TextAlign='Center'
Add-VeeField $code 434 36 ''
$submit.Add_Click({
    $values=@{}
    for($i=0;$i -lt 3;$i++){
        $v=$fields[$i].Text.Trim()
        if($v -notmatch '^[!-~]{20,500}$' -or $values.ContainsValue($v)){
            $status.Text='راجع المفاتيح الثلاثة، لازم تكون مختلفة ومن غير مسافات.'
            return
        }
        $values[$names[$i]]=$v
    }
    $submit.Enabled=$false
    $status.Text='برفع المفاتيح لخادم Vee…'
    $form.Refresh()
    try{
        $values.DEVICE_TOKEN=[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(12)).ToLowerInvariant()
        $env:WRANGLER_SEND_METRICS='false'
        $env:WRANGLER_LOG='error'
        $env:WRANGLER_LOG_SANITIZE='true'
        $env:CLOUDFLARE_ACCOUNT_ID='2a2a87d9a59670be366ca71ca75b376a'
        $values | ConvertTo-Json -Compress | & .\node_modules\.bin\wrangler.cmd secret bulk --name vee-personal-bebo-7d92 *> $null
        if($LASTEXITCODE -ne 0){throw 'setup'}
        foreach($f in $fields){ $f.Clear(); $f.Enabled=$false }
        $code.Text=($values.DEVICE_TOKEN -split '(.{4})' | Where-Object {$_}) -join '-'
        $status.Text='اتحفظت الأسرار. احتفظ بالرمز في مدير كلمات السر وأدخله بنفسك في إعدادات Vee ← الذكاء والخصوصية. ما تبعتوش في الشات أو لأي وكيل.'
    }catch{
        $submit.Enabled=$true
        $status.Text='تعذّر الحفظ. تأكد من تسجيل الدخول في Wrangler وحاول تاني.'
    }finally{$values.Clear();$v=$null}
})
[void]$form.ShowDialog()
$form.Dispose()
