param(
    [Parameter(Mandatory = $true)]
    [string] $CsvPath
)

$ErrorActionPreference = 'Stop'
$csv = (Resolve-Path -LiteralPath $CsvPath).Path
$projectRoot = Split-Path -Parent $PSScriptRoot

# Each upload has its own staging rows; only a completed stream can be promoted.
$importId = [guid]::NewGuid().ToString()
$columns = '"NPI","Ind_PAC_ID","Ind_enrl_ID","Provider Last Name","Provider First Name",' +
    '"Provider Middle Name","suff","gndr","Cred","Med_sch","Grd_yr","pri_spec",' +
    '"sec_spec_1","sec_spec_2","sec_spec_3","sec_spec_4","sec_spec_all","Telehlth",' +
    '"Facility Name","org_pac_id","num_org_mem","adr_ln_1","adr_ln_2","ln_2_sprs",' +
    '"City/Town","State","ZIP Code","Telephone Number","ind_assgn","grp_assgn","adrs_id"'

# Start psql inside the existing container without putting credentials in the command line.
function Start-PostgresProcess([string] $commands) {
    $shell = @'
export PGPASSWORD="$POSTGRES_PASSWORD" PGCLIENTENCODING=UTF8
exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" __COMMANDS__
'@.Replace('__COMMANDS__', $commands)
    $encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(($shell -replace "`r`n", "`n")))
    $start = New-Object System.Diagnostics.ProcessStartInfo
    $start.FileName = (Get-Command docker.exe -CommandType Application | Select-Object -First 1).Source
    $start.Arguments = 'compose exec -T postgres sh -c "eval \"$(echo ' + $encoded + ' | base64 -d)\""'
    $start.WorkingDirectory = $projectRoot
    $start.UseShellExecute = $false
    $start.RedirectStandardInput = $true
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    return [System.Diagnostics.Process]::Start($start)
}

# Read both output streams concurrently to prevent a full pipe from blocking the import.
function Wait-PostgresProcess($process, $stdout, $stderr) {
    $process.WaitForExit()
    return @{ ExitCode = $process.ExitCode; Output = $stdout.GetAwaiter().GetResult();
        Errors = $stderr.GetAwaiter().GetResult() }
}

$completed = $false
try {
    $copyCommands = @'
-c 'SET careflow.import_id = $$__ID__$$' -c 'COPY medicare_care_compare_staging (__COLUMNS__) FROM STDIN WITH (FORMAT csv, HEADER MATCH)'
'@.Replace('__ID__', $importId).Replace('__COLUMNS__', $columns)
    $process = Start-PostgresProcess $copyCommands
    $stdout = $process.StandardOutput.ReadToEndAsync()
    $stderr = $process.StandardError.ReadToEndAsync()
    $copyError = $null
    try {
        $stream = [IO.File]::OpenRead($csv)
        try { $stream.CopyTo($process.StandardInput.BaseStream) }
        finally { $stream.Dispose() }
    } catch { $copyError = $_ }
    finally { try { $process.StandardInput.Close() } catch { $copyError = $_ } }
    $copyResult = Wait-PostgresProcess $process $stdout $stderr
    if ($copyResult.ExitCode -ne 0 -or $copyError -or
            $copyResult.Output -notmatch '(?m)^COPY ([1-9][0-9]*)\r?$') {
        if ($copyResult.Errors) { [Console]::Error.WriteLine($copyResult.Errors) }
        throw 'CSV staging failed or contained no data rows.'
    }

    # Serialize promotions and replace the live snapshot atomically.
    $promoteCommands = @'
-c 'BEGIN' -c 'SELECT pg_advisory_xact_lock(1296385107)' -c 'TRUNCATE TABLE medicare_care_compare' -c 'INSERT INTO medicare_care_compare SELECT __COLUMNS__ FROM medicare_care_compare_staging WHERE import_id = $$__ID__$$::uuid' -c 'DELETE FROM medicare_care_compare_staging WHERE import_id = $$__ID__$$::uuid' -c 'COMMIT'
'@.Replace('__ID__', $importId).Replace('__COLUMNS__', $columns)
    $process = Start-PostgresProcess $promoteCommands
    $stdout = $process.StandardOutput.ReadToEndAsync(); $stderr = $process.StandardError.ReadToEndAsync()
    $process.StandardInput.Close()
    $promoteResult = Wait-PostgresProcess $process $stdout $stderr
    if ($promoteResult.ExitCode -ne 0) {
        if ($promoteResult.Errors) { [Console]::Error.WriteLine($promoteResult.Errors) }
        throw 'Snapshot promotion failed.'
    }
    $completed = $true
    Write-Output $copyResult.Output
} finally {
    # Best-effort cleanup never touches another upload or the previous live snapshot.
    if (-not $completed) {
        try {
            $cleanupCommands = @'
-c 'DELETE FROM medicare_care_compare_staging WHERE import_id = $$__ID__$$::uuid'
'@.Replace('__ID__', $importId)
            $cleanup = Start-PostgresProcess $cleanupCommands
            $out = $cleanup.StandardOutput.ReadToEndAsync(); $err = $cleanup.StandardError.ReadToEndAsync()
            $cleanup.StandardInput.Close()
            $null = Wait-PostgresProcess $cleanup $out $err
        } catch { }
    }
}
