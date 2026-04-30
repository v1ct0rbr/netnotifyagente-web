# PowerShell: create scheduled task to run at user logon (shows UI, no console)
param(
    [string]$TaskName = "NetNotifyAgentWeb",
    [string]$BaseDir = $PSScriptRoot
)

Write-Host "=== NetNotify Agent Web Scheduled Task Creator ==="
Write-Host "BaseDir: $BaseDir"
Write-Host "TaskName: $TaskName"

$hiddenLauncher = Join-Path $BaseDir "run-hidden.vbs"

if (-not (Test-Path $hiddenLauncher)) {
    Write-Error "run-hidden.vbs not found: $hiddenLauncher"
    exit 1
}

# Remover tarefa existente se houver
try {
    $existingTask = Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
    if ($existingTask) {
        Write-Host "Removendo tarefa agendada existente..."
        Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false
        Start-Sleep -Seconds 1
    }
} catch {
    Write-Host "Nenhuma tarefa existente encontrada."
}

$launcherEngine = 'wscript.exe'
$launcherArgs = "//B //nologo `"$hiddenLauncher`""

Write-Host "Criando tarefa agendada: $TaskName"
Write-Host "Engine: $launcherEngine"
Write-Host "Args: $launcherArgs"

try {
    $action = New-ScheduledTaskAction -Execute $launcherEngine -Argument $launcherArgs -WorkingDirectory $BaseDir
    $trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
    $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -RunOnlyIfNetworkAvailable:$false
    $principal = New-ScheduledTaskPrincipal -UserId $env:USERNAME -LogonType Interactive -RunLevel Highest

    $task = Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Settings $settings -Principal $principal -Description "NetNotify Agent Web (start at logon)" -Force

    if ($task) {
        Write-Host "Tarefa agendada criada com sucesso!"
        $verifyTask = Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
        if ($verifyTask) {
            Write-Host "Status da tarefa: $($verifyTask.State)"
        }
    } else {
        Write-Error "Falha ao criar a tarefa agendada!"
    }
} catch {
    Write-Error "Erro ao criar tarefa agendada: $($_.Exception.Message)"
    exit 1
}

Write-Host ""
Write-Host "=== Criacao da Tarefa Agendada Concluida ==="
Write-Host "Para verificar: Get-ScheduledTask -TaskName $TaskName"
Write-Host "Para executar: Start-ScheduledTask -TaskName $TaskName"
Write-Host "Para remover: Unregister-ScheduledTask -TaskName $TaskName -Confirm:`$false"
Write-Host ""
Write-Host "A tarefa sera executada automaticamente quando voce fizer logon no Windows."
