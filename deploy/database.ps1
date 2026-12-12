[CmdletBinding(DefaultParameterSetName='Verify')]
param(
    [Parameter(Mandatory,ParameterSetName='Verify')][switch]$VerifyInIsolatedDatabase,
    [Parameter(Mandatory,ParameterSetName='Prepare')][switch]$PrepareTestDatabase,
    [Parameter(Mandatory,ParameterSetName='Migrate')][switch]$Migrate,
    [Parameter(Mandatory,ParameterSetName='Migrate')][switch]$Maintenance
)
$mode = $PSCmdlet.ParameterSetName.ToLowerInvariant()
python -X utf8 "$PSScriptRoot/database.py" $mode
if ($LASTEXITCODE) { throw "Database operation failed ($LASTEXITCODE)" }
