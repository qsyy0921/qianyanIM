[CmdletBinding(DefaultParameterSetName='Inspect')]
param(
    [Parameter(ParameterSetName='Probe')][switch]$Probe,
    [Parameter(ParameterSetName='Stop')][switch]$ExerciseStop
)
$mode = if ($Probe) { 'probe' } elseif ($ExerciseStop) { 'stop-test' } else { 'inspect' }
python -X utf8 "$PSScriptRoot/runtime.py" $mode
if ($LASTEXITCODE) { throw "Preflight failed ($LASTEXITCODE)" }
