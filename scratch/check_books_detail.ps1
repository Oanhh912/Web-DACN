$res = Invoke-RestMethod -Uri 'http://localhost:8080/api/books' -Method Get
$res | Get-Member -MemberType NoteProperty | ForEach-Object { Write-Host $_.Name }
if ($res.books) {
    Write-Host "Books array length:" $res.books.Length
    $res.books[0..2] | ForEach-Object {
        Write-Host "Title: $($_.title), Price: $($_.price), Bestseller: $($_.isBestseller), Rating: $($_.rating)"
    }
}
