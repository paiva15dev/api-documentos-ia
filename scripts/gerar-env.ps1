# Cria o .env a partir do .env.example com chave e senhas aleatórias.
# Uso, na raiz do projeto:  powershell -ExecutionPolicy Bypass -File scripts\gerar-env.ps1
# Não sobrescreve um .env existente (para não trocar a senha de um banco já criado).
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')

if (Test-Path .env) {
    Write-Host '.env ja existe. Apague-o antes (e rode "docker compose down -v" se quiser senhas novas no banco).'
    exit 1
}

function New-Secret([int]$n) {
    $b = New-Object byte[] $n
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
    [Convert]::ToBase64String($b)
}
function New-Password { (New-Secret 18) -replace '[+/=]', 'x' }

$c = Get-Content .env.example
$c = $c -replace '^JWT_SECRET=.*', ('JWT_SECRET=' + (New-Secret 48))
$c = $c -replace '^DB_PASSWORD=.*', ('DB_PASSWORD=' + (New-Password))
$c = $c -replace '^S3_SECRET_KEY=.*', ('S3_SECRET_KEY=' + (New-Password))
$c = $c -replace '^RABBITMQ_PASSWORD=.*', ('RABBITMQ_PASSWORD=' + (New-Password))
$c | Set-Content .env -Encoding ascii

Write-Host '.env criado com chave e senhas aleatorias. Ajuste as portas no fim do arquivo se precisar.'
