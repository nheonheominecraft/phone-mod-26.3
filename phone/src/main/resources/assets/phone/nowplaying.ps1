# NoxPhone: reads what's playing on this computer (Spotify, or any app that shows up in Windows'
# media controls) and controls it. Reads one command per line from stdin and answers with one line
# of JSON: poll | toggle | next | prev | seek <ms> | art
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
function Await($op, [Type]$type) {
    $t = $asTaskGeneric.MakeGenericMethod($type).Invoke($null, @($op))
    $null = $t.Wait(3000)
    if (-not $t.IsCompleted) { return $null }
    $t.Result
}
$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType = WindowsRuntime]
$mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
$lastKey = ''

function Session {
    $all = @($mgr.GetSessions())
    $sp = $all | Where-Object { $_.SourceAppUserModelId -match 'Spotify' } | Select-Object -First 1
    if ($sp) { return $sp }
    $cur = $mgr.GetCurrentSession()
    if ($cur) { return $cur }
    return ($all | Select-Object -First 1)
}

function Art($props) {
    if (-not $props.Thumbnail) { return $null }
    $s = Await ($props.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
    if (-not $s) { return $null }
    $net = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($s)
    $ms = New-Object System.IO.MemoryStream
    $net.CopyTo($ms)
    $net.Dispose()
    [Convert]::ToBase64String($ms.ToArray())
}

function Poll([bool]$forceArt) {
    $s = Session
    if (-not $s) { return '{"none":true}' }
    $p = Await ($s.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
    $tl = $s.GetTimelineProperties()
    $info = $s.GetPlaybackInfo()
    $o = [ordered]@{
        app     = $s.SourceAppUserModelId
        title   = "$($p.Title)"
        artist  = "$($p.Artist)"
        album   = "$($p.AlbumTitle)"
        pos     = [long]$tl.Position.TotalMilliseconds
        dur     = [long]($tl.EndTime.TotalMilliseconds - $tl.StartTime.TotalMilliseconds)
        upd     = [long]$tl.LastUpdatedTime.ToUnixTimeMilliseconds()
        now     = [long][DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
        playing = ("$($info.PlaybackStatus)" -eq 'Playing')
        seek    = [bool]$info.Controls.IsPlaybackPositionEnabled
    }
    $key = "$($o.app)|$($o.title)|$($o.artist)"
    if ($forceArt -or $key -ne $script:lastKey) {
        $script:lastKey = $key
        try { $o.art = Art $p } catch { }
    }
    $o | ConvertTo-Json -Compress
}

while ($null -ne ($line = [Console]::In.ReadLine())) {
    try {
        $parts = $line.Trim().Split(' ')
        switch ($parts[0]) {
            'poll' { Poll $false }
            'art' { Poll $true }
            'toggle' { $s = Session; if ($s) { $null = Await ($s.TryTogglePlayPauseAsync()) ([bool]) }; '{"ok":true}' }
            'next' { $s = Session; if ($s) { $null = Await ($s.TrySkipNextAsync()) ([bool]) }; '{"ok":true}' }
            'prev' { $s = Session; if ($s) { $null = Await ($s.TrySkipPreviousAsync()) ([bool]) }; '{"ok":true}' }
            'seek' { $s = Session; if ($s) { $null = Await ($s.TryChangePlaybackPositionAsync([long]$parts[1] * 10000)) ([bool]) }; '{"ok":true}' }
            default { '{"ok":false}' }
        }
    } catch {
        (@{ err = "$($_.Exception.Message)" } | ConvertTo-Json -Compress)
    }
    [Console]::Out.Flush()
}
