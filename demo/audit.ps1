param(
    [ValidatePattern('^[a-z0-9][a-z0-9-]{0,21}$')][string]$RunId = (Get-Date -Format 'yyyyMMddHHmmss'),
    [switch]$Record
)

$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$project = "gateflow-audit-$RunId"
$auditDir = Join-Path $repo ".local/$project"
if (Test-Path -LiteralPath $auditDir) { throw "Use a fresh audit run ID." }
New-Item -ItemType Directory -Path $auditDir | Out-Null
$settings = @{
    GATEFLOW_DEMO_PROJECT = $project
    GATEFLOW_GATEWAY_IMAGE = "gateflow-audit-gateway:$RunId"
    GATEFLOW_DASHBOARD_IMAGE = "gateflow-audit-dashboard:$RunId"
    GATEFLOW_A_PORT = '18080'
    GATEFLOW_B_PORT = '18081'
    GATEFLOW_A_MGMT = '19091'
    GATEFLOW_B_MGMT = '19092'
    GATEFLOW_PROMETHEUS_PORT = '19090'
    GATEFLOW_GRAFANA_PORT = '13000'
    GATEFLOW_DASHBOARD_PORT = '13001'
    GATEFLOW_DB_SUBNET = '10.78.37.0/24'
    GATEFLOW_DB_ADDRESS = '10.78.37.10'
    GATEFLOW_DASHBOARD_URL = 'http://127.0.0.1:13001'
    GATEFLOW_TEST_CREDENTIALS = Join-Path $auditDir 'demo-credentials.json'
    GATEFLOW_TEST_OUTPUT = Join-Path $auditDir 'browser-artifacts'
    GATEFLOW_SCREENSHOT = Join-Path $auditDir 'dashboard.png'
    GATEFLOW_HEALTH_SCREENSHOT = Join-Path $auditDir 'upstreams.png'
    GATEFLOW_VIDEO = if ($Record) { '1' } else { '0' }
    PLAYWRIGHT_BROWSERS_PATH = Join-Path $repo '.local/playwright'
}
$previous = @{}
foreach ($variable in $settings.Keys) {
    $previous[$variable] = [Environment]::GetEnvironmentVariable($variable, 'Process')
    [Environment]::SetEnvironmentVariable($variable, $settings[$variable], 'Process')
}

function Invoke-AuditStep([string]$name, [scriptblock]$command) {
    Write-Output "Running $name"
    $log = Join-Path $auditDir "$name.log"
    & $command *> $log
    if ($LASTEXITCODE -ne 0) {
        throw "Audit step $name failed. Details are in $log"
    }
}

Push-Location $repo
try {
    Invoke-AuditStep 'startup' { python -u demo/manage.py up }
    Invoke-AuditStep 'smoke' { python -u demo/manage.py smoke --faults }
    Invoke-AuditStep 'control' { python -u demo/control_test.py }
    Invoke-AuditStep 'distributed' { python -u demo/audit_test.py }
    Push-Location dashboard
    try {
        Invoke-AuditStep 'browser' { npm.cmd test }
    } finally {
        Pop-Location
    }
} finally {
    try {
        Invoke-AuditStep 'stop' { python -u demo/manage.py down }
    } finally {
        Pop-Location
        foreach ($variable in $previous.Keys) {
            [Environment]::SetEnvironmentVariable($variable, $previous[$variable], 'Process')
        }
    }
}
