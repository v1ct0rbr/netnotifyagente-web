# Script de instalação de serviço NetNotify Agent Web
# Execução: PowerShell -ExecutionPolicy Bypass -File install-service.ps1 "C:\caminho\instalacao"

param(
    [string]$InstallPath = (Get-Location).Path,
    [string]$JavaPath = "",
    [switch]$Pause
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Throw-Error {
    param(
        [string]$Message,
        [int]$Code = 1
    )
    Write-Host $Message
    exit $Code
}

function Resolve-AbsolutePath {
    param([string]$Path)
    if ([string]::IsNullOrWhiteSpace($Path)) {
        return $null
    }
    $trimmed = $Path.Trim('"')
    try {
        return (Resolve-Path -LiteralPath $trimmed -ErrorAction Stop).ProviderPath
    } catch {
        return $null
    }
}

function Get-AgentJar {
    param([string]$BasePath)
    $pattern = Join-Path $BasePath 'netnotifyagent-web-*.jar'
    $candidate = Get-ChildItem -Path $pattern -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch '-(sources|javadoc|tests)\.jar$' } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
    if ($candidate) {
        return $candidate.FullName
    }
    return $null
}

function Remove-ServiceIfExists {
    param([string]$ServiceName)
    $existing = Get-Service -Name $ServiceName -ErrorAction SilentlyContinue
    if (-not $existing) {
        return
    }
    Write-Host "Serviço existente encontrado: $ServiceName"
    Stop-Service -Name $ServiceName -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 1
    sc.exe delete $ServiceName | Out-Null
    Start-Sleep -Seconds 1
}

function Get-InteractiveUsernames {
    try {
        $output = quser 2>$null
    } catch {
        Write-Host 'Não foi possível executar quser; usando usuário atual'
        return @($env:USERNAME)
    }

    if (-not $output) {
        return @($env:USERNAME)
    }

    $users = @()
    foreach ($line in $output) {
        if ($line -match '^\s*USERNAME') { continue }
        $parts = $line -split '\s+' | Where-Object { $_ -ne '' }
        if ($parts.Count -ge 1) {
            $userName = $parts[0].TrimStart('>')
            if ($userName) {
                $users += $userName
            }
        }
    }

    if (-not $users) {
        return @($env:USERNAME)
    }

    return $users | Select-Object -Unique
}

function Get-ProfileUsernames {
    $profileKey = 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\ProfileList'
    $users = @()

    try {
        Get-ChildItem -Path $profileKey -ErrorAction Stop | ForEach-Object {
            $sidKey = $_
            try {
                $props = Get-ItemProperty -Path $sidKey.PSPath -Name 'ProfileImagePath' -ErrorAction Stop
                $profilePath = $props.ProfileImagePath
            } catch {
                return
            }

            if (-not $profilePath -or $profilePath -notlike '*\Users\*') {
                return
            }

            try {
                $sid = New-Object System.Security.Principal.SecurityIdentifier($sidKey.PSChildName)
                $ntAccount = $sid.Translate([System.Security.Principal.NTAccount])
                $account = $ntAccount.Value

                if ($account -and $account -notmatch '^(NT AUTHORITY|SYSTEM)$') {
                    $users += $account
                }
            } catch {
                # Ignora SIDs que não podem ser traduzidos
            }
        }
    } catch {
        Write-Host "Não foi possível enumerar perfis de usuário via registro: $($_.Exception.Message)"
    }

    return $users | Select-Object -Unique
}

function Get-TargetUsernames {
    $all = @()

    $interactive = Get-InteractiveUsernames
    if ($interactive) {
        $all += $interactive
    }

    $profiles = Get-ProfileUsernames
    if ($profiles) {
        $all += $profiles
    }

    if (-not $all) {
        return @($env:USERNAME)
    }

    return $all | Sort-Object -Unique
}

function Use-ScheduledTasksModule {
    try {
        Import-Module ScheduledTasks -ErrorAction Stop
        return $true
    } catch {
        Write-Host 'Módulo ScheduledTasks não disponível; usando schtasks.exe (compatível com Windows 7).'
        return $false
    }
}

function Ensure-ScheduledTaskForUsers {
    param(
        [string]$LauncherEngine,
        [string]$LauncherArgs
    )

    $users = Get-TargetUsernames

    $useScheduledModule = Use-ScheduledTasksModule

    foreach ($user in $users) {
        $sanitized = ($user -replace '[^A-Za-z0-9]', '_')
        $taskName = "NetNotifyAgentWeb-$sanitized"
        $account = $user

        Write-Host "Configurando tarefa agendada para $($user) (tarefa: $taskName, conta: $account)..."

        if ($useScheduledModule) {
            try {
                Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction SilentlyContinue
            } catch {
                # ignore
            }
            try {
                $action = New-ScheduledTaskAction -Execute $LauncherEngine -Argument $LauncherArgs
                $trigger = New-ScheduledTaskTrigger -AtLogOn -User $account
                $principal = New-ScheduledTaskPrincipal -UserId $account -RunLevel Highest -LogonType Interactive
                Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Force | Out-Null
                Write-Host ('Tarefa {0} criada para {1} (conta: {2})' -f $taskName, $user, $account)
            } catch {
                Write-Host "Falha ao criar tarefa para $($user) (conta: $account): $($_.Exception.Message)"
            }
        } else {
            try {
                schtasks.exe /Delete /TN $taskName /F 2>$null | Out-Null
            } catch {
                # ignore
            }
            try {
                $taskCommand = "$LauncherEngine $LauncherArgs"
                schtasks.exe /Create /TN $taskName /TR $taskCommand /SC ONLOGON /RU $account /RL HIGHEST /F | Out-Null
                Write-Host ('Tarefa {0} criada (via schtasks.exe) para {1} (conta: {2})' -f $taskName, $user, $account)
            } catch {
                Write-Host "Falha ao criar tarefa (via schtasks.exe) para $($user) (conta: $account): $($_.Exception.Message)"
            }
        }
    }
}

function Ensure-PeriodicRefreshTask {
    param(
        [string]$InstallPath
    )

    $taskName = 'NetNotifyAgentWeb-RefreshUserTasks'
    $refreshScript = Join-Path $InstallPath 'refresh-user-tasks.ps1'
    $refreshRunner = Join-Path $InstallPath 'run-refresh-user-tasks.bat'

    if (-not (Test-Path $refreshScript -PathType Leaf)) {
        Write-Host "Script de atualização de tarefas de usuário não encontrado em $refreshScript. Ignorando criação da tarefa periódica."
        return
    }

    if (-not (Test-Path $refreshRunner -PathType Leaf)) {
        Write-Host "Wrapper run-refresh-user-tasks.bat não encontrado em $refreshRunner. Ignorando criação da tarefa periódica."
        return
    }

    Write-Host "Configurando tarefa agendada periódica ($taskName) para atualizar tarefas de logon dos usuários..."

    $useScheduledModule = Use-ScheduledTasksModule

    if ($useScheduledModule) {
        try {
            Unregister-ScheduledTask -TaskName $taskName -Confirm:$false -ErrorAction SilentlyContinue
        } catch {
            # ignore
        }

        $action = New-ScheduledTaskAction -Execute 'cmd.exe' -Argument "/c `"$refreshRunner`"" -WorkingDirectory $InstallPath
        $startTime = (Get-Date).AddMinutes(1)
        $interval = New-TimeSpan -Minutes 5
        $duration = [TimeSpan]::FromDays(3650)
        $trigger = New-ScheduledTaskTrigger -Once -At $startTime -RepetitionInterval $interval -RepetitionDuration $duration
        $principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -RunLevel Highest
        $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable

        try {
            Register-ScheduledTask -TaskName $taskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
            Write-Host "Tarefa periódica $taskName criada/atualizada com sucesso."
        } catch {
            Write-Host "Falha ao criar tarefa periódica ${taskName}: $($_.Exception.Message)"
        }
    } else {
        try {
            schtasks.exe /Delete /TN $taskName /F 2>$null | Out-Null
        } catch {
            # ignore
        }

        try {
            $taskCommand = "cmd.exe /c `"$refreshRunner`""
            schtasks.exe /Create /TN $taskName /TR $taskCommand /SC MINUTE /MO 5 /RU SYSTEM /RL HIGHEST /F | Out-Null
            Write-Host "Tarefa periódica $taskName criada/atualizada com sucesso (via schtasks.exe)."
        } catch {
            Write-Host "Falha ao criar tarefa periódica ${taskName} (via schtasks.exe): $($_.Exception.Message)"
        }
    }
}

# Configurações principais
$ServiceName = 'NetNotifyAgentWeb'
$DisplayName = 'NetNotify Agent Web'

$InstallPath = Resolve-AbsolutePath $InstallPath
if (-not $InstallPath) {
    Throw-Error "Erro: o caminho de instalação '$InstallPath' é inválido."
}

$JarFile = Get-AgentJar -BasePath $InstallPath
if ($JarFile) {
    $JarFile = Resolve-AbsolutePath $JarFile
}
$LibsDir = Join-Path $InstallPath 'libs'

Write-Host "Instalando $DisplayName em: $InstallPath"
if (-not $JarFile) {
    Throw-Error "Erro: nenhum arquivo netnotifyagent-web-*.jar foi encontrado em $InstallPath"
}
if (-not (Test-Path $LibsDir)) {
    Throw-Error "Erro: diretório libs não encontrado em $InstallPath"
}

$ResourcesPath = Join-Path $InstallPath 'resources'
if (Test-Path $ResourcesPath) {
    Write-Host 'Aplicando permissões na pasta resources...'
    icacls "$ResourcesPath" /grant "*S-1-5-32-545:(OI)(CI)M" /T /C | Out-Null
}

Write-Host 'Verificando e removendo serviço existente (caso exista)...'
Remove-ServiceIfExists -ServiceName $ServiceName

$RunBat = Join-Path $InstallPath 'run.bat'
if (-not (Test-Path $RunBat -PathType Leaf)) {
    Throw-Error "Erro: script run.bat não encontrado em $InstallPath"
}

$HiddenLauncher = Join-Path $InstallPath 'run-hidden.vbs'
if (-not (Test-Path $HiddenLauncher -PathType Leaf)) {
    Throw-Error "Erro: script run-hidden.vbs não encontrado em $InstallPath"
}

$TaskLauncherEngine = 'wscript.exe'
$TaskLauncherArgs = "//B //nologo `"$HiddenLauncher`""

Write-Host 'Garantindo tarefas agendadas para usuários logados...'
Ensure-ScheduledTaskForUsers -LauncherEngine $TaskLauncherEngine -LauncherArgs $TaskLauncherArgs

Write-Host 'Configurando tarefa periódica para atualização de tarefas de usuário...'
Ensure-PeriodicRefreshTask -InstallPath $InstallPath
Write-Host ''
Write-Host 'Instalação concluída.'
Write-Host 'As tarefas agendadas do NetNotify Agent Web foram configuradas.'
Write-Host 'O agente será executado automaticamente no logon dos usuários configurados.'
if ($Pause) {
    Write-Host ''
    Read-Host 'Pressione Enter para sair...'
}

exit 0
