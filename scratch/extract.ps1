$filePath = 'C:\Users\Oanhh\.gemini\antigravity\brain\49963e49-cb13-4a29-89d7-37e9e76d4f56\.system_generated\logs\transcript_full.jsonl'
$reader = [System.IO.File]::OpenText($filePath)
$count = 0
while (($line = $reader.ReadLine()) -ne $null) {
    $count++
    if ($count -eq 2412) {
        $data = $line | ConvertFrom-Json
        [System.IO.File]::WriteAllText('scratch\req6.txt', $data.content, [System.Text.Encoding]::UTF8)
        Write-Output "Found and written line 2412, length: $($data.content.Length)"
        break
    }
}
$reader.Close()
