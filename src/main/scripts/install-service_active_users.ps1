# Script de instalação para usuários ativos (NetNotify Agent Web)
# Versão simplificada - instala apenas para os usuários atualmente logados

param(
    [string]$InstallPath = (Get-Location).Path,
    [string]$JavaPath = "",
    [switch]$Pause
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Resolve-AbsolutePath {
    param([string]$Path)
    if ([string]::IsNullOrWhiteSpace($Path)) { return $null }
    $trimmed = $Path.Trim('"')
    try {
        return (Resolve-Path -LiteralPath $trimmed -ErrorAction Stop).ProviderPath
    } catch {
        return $null
    }
}

function Get-InteractiveUsernames {
    try {
        $output = quser 2>$null
    } catch {
        Write-Host 'Não foi possível executar quser; usando usuário atual'
        return @($env:USERNAME)
    }

    if (-not $output) { return @($env:USERNAME) }

    $users = @()
    foreach ($line in $output) {
        if ($line -match '^\s*USERNAME') { continue }
        $parts = $line -split '\s+' | Where-Object { $_ -ne '' }
        if ($parts.Count -ge 1) {
            $userName = $parts[0].TrimStart('>')
            if ($userName) { $users += $userName }
        }
    }

    if (-not $users) { return @($env:USERNAME) }
    return $users | Select-Object -Unique
}

$InstallPath = Resolve-AbsolutePath $InstallPath
if (-not $InstallPath) {
    Write-Host "Erro: caminho de instalação inválido."
    exit 1
}

$HiddenLauncher = Join-Path $InstallPath 'run-hidden.vbs'
if (-not (Test-Path $HiddenLauncher -PathType Leaf)) {
    Write-Host "Erro: run-hidden.vbs não encontrado em $InstallPath"
    exit 1
}

$users = Get-InteractiveUsernames

try {
    Import-Module ScheduledTasks -ErrorAction Stop
} catch {
    Write-Host "Módulo ScheduledTasks não disponível."
    exit 1
}

foreach ($user in $users) {
    $sanitized = ($user -replace '[^A-Za-z0-9]', '_')
    $taskName = "NetNotifyAgentWeb-$sanitized"
    $account = $user

    Write-Host "Configurando tarefa para $user (tarefa: $taskName)..."
    try {
        Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction SilentlyContinue
    } catch {}

    try {
        $action = New-ScheduledTaskAction -Execute 'wscript.exe' -Argument "//B //nologo `"$HiddenLauncher`""
        $trigger = New-ScheduledTaskTrigger -AtLogOn -User $account
        $principal = New-ScheduledTaskPrincipal -UserId $account -RunLevel Highest -LogonType Interactive
        Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Force | Out-Null
        Write-Host "Tarefa $taskName criada para $user"
    } catch {
        Write-Host "Falha ao criar tarefa para $user: $($_.Exception.Message)"
    }
}

if ($Pause) {
    Read-Host 'Pressione Enter para sair...'
}

exit 0
