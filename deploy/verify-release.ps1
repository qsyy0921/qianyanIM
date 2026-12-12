[CmdletBinding()]
param(
 [Parameter(Mandatory,ParameterSetName='Stage')][switch]$BuildTwice,
 [Parameter(Mandatory,ParameterSetName='Stage')][switch]$StageOnly,
 [Parameter(Mandatory,ParameterSetName='Isolated')][switch]$VerifyStagedIsolated,
 [Parameter(Mandatory,ParameterSetName='Activate')][switch]$ActivateStaged
)
$ErrorActionPreference = 'Stop'
. "$env:LOCALAPPDATA\qianyanIM\activate.ps1"
python -X utf8 "$PSScriptRoot/verify-release.py" $PSCmdlet.ParameterSetName
if ($LASTEXITCODE) { throw "Release verification failed" }
