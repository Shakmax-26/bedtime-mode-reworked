# Post test notifications to a phone connected with adb (Windows PowerShell version of test-notify.sh).
#
#   .\scripts\test-notify.ps1                          plain notification from the shell
#   .\scripts\test-notify.ps1 direct Mom "+65 8123 4567"   one-to-one message from "Mom"
#   .\scripts\test-notify.ps1 group Family Mom             group "Family", message from "Mom"
#   .\scripts\test-notify.ps1 group Family Bob -Others "Ann,Tom" -Bundle
#   .\scripts\test-notify.ps1 direct Mom -Count 3 -NoChatId
#
# direct / group need the DEBUG build installed: its test messages count as a messaging app
# ("Test messages (debug)" in Messages from). See DebugNotifyReceiver.kt for what each option does.
param(
    [string]$Mode = "plain",
    [string]$Name = "",
    [string]$Third = "",
    [string]$Others = "",
    [int]$Count = 1,
    [switch]$Bundle,
    [switch]$NoFlag,
    [switch]$NoChatId,
    [switch]$Bot,
    [string]$Package = "io.github.shakmax26.bedtimemode.debug"
)
$receiver = "$Package/app.bedtimemode.DebugNotifyReceiver"
$text = "'Test $(Get-Date -Format HH:mm:ss)'"
function Quote([string]$s) { "'" + $s.Replace("'", "") + "'" }

$extra = @("--ei", "count", "$Count")
if ($Others) { $extra += @("--es", "others", (Quote $Others)) }
if ($Bundle) { $extra += @("--ez", "bundle", "true") }
if ($NoFlag) { $extra += @("--ez", "noflag", "true") }
if ($NoChatId) { $extra += @("--ez", "nochatid", "true") }
if ($Bot) { $extra += @("--ez", "bot", "true") }

switch ($Mode) {
    "direct" {
        $sender = if ($Name) { $Name } else { "Mom" }
        adb shell am broadcast -n $receiver --es kind direct --es sender (Quote $sender) --es number (Quote $Third) --es text $text @extra
    }
    "group" {
        $group = if ($Name) { $Name } else { "Family" }
        $sender = if ($Third) { $Third } else { "Mom" }
        adb shell am broadcast -n $receiver --es kind group --es group (Quote $group) --es sender (Quote $sender) --es text $text @extra
    }
    default {
        adb shell cmd notification post -S bigtext -t "Test $(Get-Date -Format HH:mm:ss)" "bedtime-test-$(Get-Random)" "Should be hidden during bedtime"
    }
}
