# Disc Den screenshot runner (adapted from Cartridge Den): reads steps.txt, logs to store-assets\screenshots\raw\log.txt
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj = (Resolve-Path (Join-Path $here '..\..')).Path
$raw = Join-Path $proj 'store-assets\screenshots\raw9'
New-Item -ItemType Directory -Force $raw | Out-Null
New-Item -ItemType Directory -Force (Join-Path $here 'backup') | Out-Null
$log = Join-Path $raw 'log.txt'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
"=== run $(Get-Date) ===" | Out-File $log -Encoding utf8
function L($s) { "$s" | Out-File $log -Append -Encoding utf8 }
function A { & $adb @args 2>&1 | ForEach-Object { L $_ } }
function DumpUi {
  $tx = Join-Path $raw '_t.xml'
  for ($i = 0; $i -lt 5; $i++) {
    if (Test-Path $tx) { Remove-Item $tx -Force }
    & $adb shell rm -f /sdcard/ddshoot/_t.xml 2>$null | Out-Null
    A shell uiautomator dump /sdcard/ddshoot/_t.xml
    A pull /sdcard/ddshoot/_t.xml $tx
    if (Test-Path $tx) {
      $raw0 = Get-Content $tx -Raw -Encoding UTF8
      if ($raw0 -match "isn't responding|is not responding") {
        [xml]$d0 = $raw0
        $w = $d0.SelectNodes('//node') | Where-Object { $_.text -eq 'Wait' } | Select-Object -First 1
        if ($w -ne $null) {
          $m0 = [regex]::Match($w.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
          $x0 = [int](([int]$m0.Groups[1].Value + [int]$m0.Groups[3].Value) / 2); $y0 = [int](([int]$m0.Groups[2].Value + [int]$m0.Groups[4].Value) / 2)
          L "dismissed a 'not responding' dialog (Wait)"; A shell input tap $x0 $y0
          Start-Sleep -Seconds 3; continue
        }
      }
      return $tx
    }
    Start-Sleep -Milliseconds 1500
  }
  return $tx
}
A devices
A shell mkdir -p /sdcard/ddshoot
$abort = $false
foreach ($line in Get-Content (Join-Path $here 'steps9.txt') -Encoding UTF8) {
  $t = $line.Trim()
  if ($t -eq '' -or $t.StartsWith('#')) { continue }
  $sp = $t.IndexOf(' ')
  if ($sp -lt 0) { $cmd = $t; $rest = '' } else { $cmd = $t.Substring(0, $sp); $rest = $t.Substring($sp + 1) }
  L "> $t"
  switch ($cmd) {
    'sh'   { A shell $rest }
    'wait' { Start-Sleep -Milliseconds ([int]([double]$rest * 1000)) }
    'shot' { A shell screencap -p "/sdcard/ddshoot/$rest.png"; A pull "/sdcard/ddshoot/$rest.png" (Join-Path $raw "$rest.png") }
    'dump' { A shell uiautomator dump "/sdcard/ddshoot/$rest.xml"; A pull "/sdcard/ddshoot/$rest.xml" (Join-Path $raw "$rest.xml") }
    'pull' { $p = $rest.Split('|'); A pull $p[0].Trim() (Join-Path $proj $p[1].Trim()) }
    'push' { $p = $rest.Split('|'); A push (Join-Path $proj $p[0].Trim()) $p[1].Trim() }
    'tapt' {
      $tx = DumpUi
      [xml]$doc = Get-Content $tx -Encoding UTF8
      $n = $doc.SelectNodes('//node') | Where-Object { $_.text -eq $rest } | Select-Object -First 1
      if ($n -eq $null) { $n = $doc.SelectNodes('//node') | Where-Object { $_.text -like "*$rest*" } | Select-Object -First 1 }
      if ($n -eq $null) { L "ABORT: text not found: $rest"; $abort = $true }
      else {
        $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        $x = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2); $y = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
        L "tap '$rest' at $x $y"; A shell input tap $x $y
      }
    }
    'scrollto' {
      $found = $false
      for ($k = 0; $k -lt 8; $k++) {
        $tx = DumpUi
        [xml]$doc = Get-Content $tx -Encoding UTF8
        $n = $doc.SelectNodes('//node') | Where-Object { $_.text -eq $rest } | Select-Object -First 1
        if ($n -eq $null) { $n = $doc.SelectNodes('//node') | Where-Object { $_.text -like "$rest*" } | Select-Object -First 1 }
        if ($n -ne $null) {
          $mm = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
          $cy = [int](([int]$mm.Groups[2].Value + [int]$mm.Groups[4].Value) / 2)
          if ($cy -le 1750) { $found = $true; L "scrollto '$rest' found after $k swipes (y=$cy)"; break }
          A shell input swipe 540 1500 540 900 400
          Start-Sleep -Seconds 1
          continue
        }
        A shell input swipe 540 1700 540 900 400
        Start-Sleep -Seconds 1
      }
      if (-not $found) { L "ABORT: scrollto not found: $rest"; $abort = $true }
    }
    'tryt' {
      $tx = DumpUi
      [xml]$doc = Get-Content $tx -Encoding UTF8
      $n = $doc.SelectNodes('//node') | Where-Object { $_.text -eq $rest } | Select-Object -First 1
      if ($n -eq $null) { L "tryt: '$rest' not on screen, skipped" }
      else {
        $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        $x = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2); $y = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
        L "tryt '$rest' at $x $y"; A shell input tap $x $y; Start-Sleep -Seconds 2
      }
    }
    'waitfree' {
      & $adb -s emulator-5664 emu kill 2>$null | Out-Null
      Start-Sleep -Seconds 5
      $t0 = Get-Date
      while ($true) {
        $lst = (& $adb devices 2>$null | Out-String) -split "`n" | Where-Object { $_ -match '^emulator-\d+\s' }
        if (@($lst).Count -eq 0) { L "no emulator running; starting mine"; break }
        $mins = [int]((Get-Date) - $t0).TotalMinutes
        if ($mins -ge 180) { L "ABORT: another emulator still running after 3 hours"; $abort = $true; break }
        if ($mins % 5 -eq 0) { L ("waiting for other emulator(s) to close: " + (($lst | ForEach-Object { ($_ -split '\s')[0] }) -join ', ')) }
        Start-Sleep -Seconds 60
      }
    }
    'waitfor' {
      $ok = $false
      for ($k = 0; $k -lt 30; $k++) {
        $tx = DumpUi
        if (Test-Path $tx) {
          [xml]$doc = Get-Content $tx -Encoding UTF8
          $n = $doc.SelectNodes('//node') | Where-Object { $_.text -like "*$rest*" -or $_.'content-desc' -like "*$rest*" } | Select-Object -First 1
          if ($n -ne $null) { $ok = $true; L "waitfor '$rest' ok after $k tries"; break }
        }
        Start-Sleep -Seconds 4
      }
      if (-not $ok) { L "ABORT: waitfor timed out: $rest"; $abort = $true }
    }
    'killold' {
      # stop only this project's own earlier test runners (run.ps1 / run2.ps1 in this folder)
      Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" | Where-Object {
        $_.CommandLine -and ($_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run.ps1*' -or $_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run2.ps1*' -or $_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run3.ps1*' -or $_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run4.ps1*' -or $_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run5.ps1*' -or $_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run6.ps1*' -or $_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run7.ps1*' -or $_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run8.ps1*' -or ($_.CommandLine -like '*PS1 Emulator\store-assets\shoot\run6.ps1*' -and $_.ProcessId -lt $PID -and $false)) -and $_.ProcessId -ne $PID
      } | ForEach-Object { L "stopping old runner pid $($_.ProcessId)"; Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
      # (no longer touches any other emulator: one emulator at a time, other chats' emulators are left alone)
    }
    'mkavd' {
      $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
      $avdHome = Join-Path $env:USERPROFILE '.android\avd'
      L ("AVDs: " + ((& (Join-Path $sdk 'emulator\emulator.exe') -list-avds) -join ', '))
      $name = $rest
      $dst = Join-Path $avdHome "$name.avd"
      if (-not (Test-Path (Join-Path $dst 'config.ini'))) {
        $srcIni = Get-Content (Join-Path $avdHome 'Medium_Phone_API_37.0.ini')
        $src = (($srcIni | Where-Object { $_ -like 'path=*' }) -join '').Substring(5)
        L "source AVD folder: $src"
        New-Item -ItemType Directory -Force $dst | Out-Null
        foreach ($f in @('config.ini')) {
          (Get-Content (Join-Path $src $f)) | ForEach-Object {
            $_ -replace '^AvdId=.*', "AvdId=$name" -replace '^avd\.ini\.displayname=.*', "avd.ini.displayname=$name"
          } | Set-Content (Join-Path $dst $f) -Encoding ascii
        }
        $target = ($srcIni | Where-Object { $_ -like 'target=*' }) -join ''
        @("avd.ini.encoding=UTF-8", "path=$dst", "path.rel=avd\$name.avd", $target) | Set-Content (Join-Path $avdHome "$name.ini") -Encoding ascii
        L "created AVD $name (clone of Medium_Phone_API_37.0 config)"
      } else { L "AVD $name already exists" }
    }
    'emudiag' {
      $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
      $out = Join-Path $raw 'emu_out.txt'; $err = Join-Path $raw 'emu_err.txt'
      $p = Start-Process -FilePath (Join-Path $sdk 'emulator\emulator.exe') -ArgumentList $rest -WindowStyle Hidden -PassThru -RedirectStandardOutput $out -RedirectStandardError $err
      L "emulator pid $($p.Id)"
      Start-Sleep -Seconds 40
      if ($p.HasExited) { L "emulator EXITED code $($p.ExitCode)"; $abort = $true } else { L "emulator still running" }
      Get-Content $out -ErrorAction SilentlyContinue | Select-Object -Last 40 | ForEach-Object { L "out: $_" }
      Get-Content $err -ErrorAction SilentlyContinue | Select-Object -Last 40 | ForEach-Object { L "err: $_" }
      $avd = Join-Path $env:USERPROFILE '.android\avd'
      Get-ChildItem $avd | ForEach-Object { L "avd dir: $($_.Name)" }
      Get-Content (Join-Path $avd 'DiscDen_Test.ini') -ErrorAction SilentlyContinue | ForEach-Object { L "ini: $_" }
    }
    'tapc' {
      $tx = DumpUi
      [xml]$doc = Get-Content $tx -Encoding UTF8
      $n = $doc.SelectNodes('//node') | Where-Object { $_.'content-desc' -like "*$rest*" } | Select-Object -First 1
      if ($n -eq $null) { L "ABORT: desc not found: $rest"; $abort = $true }
      else {
        $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        $x = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2); $y = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
        L "tap desc '$rest' at $x $y"; A shell input tap $x $y
      }
    }
    'tryc' {
      $tx = DumpUi
      [xml]$doc = Get-Content $tx -Encoding UTF8
      $n = $doc.SelectNodes('//node') | Where-Object { $_.'content-desc' -like "*$rest*" } | Select-Object -First 1
      if ($n -eq $null) { L "tryc: '$rest' not on screen, skipped" }
      else {
        $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        $x = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2); $y = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
        L "tryc '$rest' at $x $y"; A shell input tap $x $y; Start-Sleep -Seconds 2
      }
    }
    'saverot' {
      $script:accRot = (& $adb shell settings get system accelerometer_rotation 2>$null | Out-String).Trim()
      $script:usrRot = (& $adb shell settings get system user_rotation 2>$null | Out-String).Trim()
      L "saved rotation: accelerometer_rotation=$($script:accRot) user_rotation=$($script:usrRot)"
      A shell settings put system accelerometer_rotation 0
      A shell settings put system user_rotation 0
    }
    'restorerot' {
      if ($script:usrRot -match '^\d+$') { A shell settings put system user_rotation $script:usrRot }
      if ($script:accRot -match '^\d+$') { A shell settings put system accelerometer_rotation $script:accRot }
      L "restored rotation"
    }
    'swp' {
      $sz = (& $adb shell wm size 2>$null | Out-String)
      $mm = [regex]::Matches($sz, '(\d+)x(\d+)'); $mm = $mm[$mm.Count - 1]
      $w = [int]$mm.Groups[1].Value; $h = [int]$mm.Groups[2].Value
      $r = (& $adb shell settings get system user_rotation 2>$null | Out-String).Trim()
      if ($r -eq '1' -or $r -eq '3') { $t = $w; $w = $h; $h = $t }
      $x = [int]($w / 2); $y1 = [int]($h * 0.85); $y2 = [int]($h * 0.25)
      L "swipe up $x $y1 -> $x $y2 (screen $w x $h)"; A shell input swipe $x $y1 $x $y2 350
    }
    'holdc' {
      $p = $rest.Split('|'); $desc = $p[0].Trim(); $ms = $p[1].Trim()
      $tx = DumpUi
      [xml]$doc = Get-Content $tx -Encoding UTF8
      $n = $doc.SelectNodes('//node') | Where-Object { $_.'content-desc' -like "*$desc*" } | Select-Object -First 1
      if ($n -eq $null) { L "ABORT: desc not found: $desc"; $abort = $true }
      else {
        $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        $x = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2); $y = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
        L "hold desc '$desc' at $x $y for $ms ms"
        Start-Process -FilePath $adb -ArgumentList @('-s', $env:ANDROID_SERIAL, 'shell', "input swipe $x $y $x $y $ms") -WindowStyle Hidden
      }
    }
    'holdt' {
      $p = $rest.Split('|'); $txt = $p[0].Trim(); $ms = $p[1].Trim()
      $tx = DumpUi
      [xml]$doc = Get-Content $tx -Encoding UTF8
      $n = $doc.SelectNodes('//node') | Where-Object { $_.text -eq $txt } | Select-Object -First 1
      if ($n -eq $null) { L "ABORT: text not found: $txt"; $abort = $true }
      else {
        $m = [regex]::Match($n.bounds, '\[(\d+),(\d+)\]\[(\d+),(\d+)\]')
        $x = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2); $y = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
        L "hold text '$txt' at $x $y for $ms ms"
        A shell input swipe $x $y $x $y $ms
      }
    }
    'gradle' {
      $jbr = Join-Path $env:USERPROFILE '.jdks\jbr-21.0.11'
      if (Test-Path $jbr) { $env:JAVA_HOME = $jbr; L "JAVA_HOME = $jbr" }
      Push-Location $proj
      cmd /c "gradlew.bat $rest --console=plain" 2>&1 | ForEach-Object { L $_ }
      $gx = $LASTEXITCODE
      L "gradle exit $gx"
      if ($gx -ne 0) { L "ABORT: gradle build failed"; $abort = $true }
      Pop-Location
    }
    'boot' {
      for ($i = 0; $i -lt 240; $i++) {
        $v = (& $adb shell getprop sys.boot_completed 2>$null | Out-String).Trim()
        if ($v -eq '1') { L "booted after $($i*2)s"; break }
        Start-Sleep -Seconds 2
      }
      if ($v -ne '1') { L "ABORT: emulator did not boot"; $abort = $true }
      else {
        for ($j = 0; $j -lt 90; $j++) {
          $m = (& $adb shell "ls /sdcard/Download >/dev/null 2>&1 && touch /sdcard/Download/.ddok 2>/dev/null && echo ok" 2>$null | Out-String).Trim()
          if ($m -eq 'ok') { L "storage ready after $($j*2)s"; break }
          Start-Sleep -Seconds 2
        }
        if ($m -ne 'ok') { L "ABORT: storage not ready"; $abort = $true }
        & $adb shell rm -f /sdcard/Download/.ddok 2>$null | Out-Null
      }
    }
    'install' { A install -r (Join-Path $proj $rest) }
    'win'    { cmd /c $rest 2>&1 | ForEach-Object { L $_ } }
    'start'  { Start-Process -FilePath 'cmd.exe' -ArgumentList "/c $rest" -WindowStyle Minimized; L 'started' }
    'serial' { $env:ANDROID_SERIAL = $rest; L "serial = $rest" }
    'need' {
      $p = $rest.Split('|'); $f = Join-Path $proj $p[0].Trim(); $min = [long]$p[1]
      if ((Test-Path $f) -and ((Get-Item $f).Length -ge $min)) { L "ok: $((Get-Item $f).Length) bytes" }
      else { L "ABORT: $f missing or smaller than $min bytes"; $abort = $true }
    }
  }
  if ($abort) { break }
}
L "=== done $(Get-Date) ==="
L "final: phone run, no emulator to stop"
if ($script:usrRot -match '^\d+$') { & $adb shell settings put system user_rotation $script:usrRot 2>$null | Out-Null }
if ($script:accRot -match '^\d+$') { & $adb shell settings put system accelerometer_rotation $script:accRot 2>$null | Out-Null }
