#!/bin/sh
# Brings the emulator that reactivecircus/android-emulator-runner has booted to a state the UI
# tests can use. android.yml runs it first in the script of the runner; the device is the only
# one adb sees.

# The newest image reports a finished boot before its package service can install an APK.
package_service() {
	for i in $(seq 60); do
		adb shell pm path android >/dev/null 2>&1 && return
		sleep 5
	done
}
package_service

# Right after the boot the runner presses MENU to unlock the screen. A launcher that has no
# window to take the key yet does not answer it, and the dialog of its ANR then holds the
# focus: the touches of the tests go to the dialog and no text toolbar shows. With the error
# dialogs hidden a later ANR closes its process instead; a dialog shown already is closed
# at the end.
adb shell settings put global hide_error_dialogs 1

# Waits until the system server has kept running for a minute, then for the package service
# it may have restarted.
server=$(adb shell pidof system_server)
same=0
for i in $(seq 60); do
	sleep 5
	now=$(adb shell pidof system_server)
	if [ -n "$now" ] && [ "$now" = "$server" ]; then
		same=$((same + 1))
		[ $same -ge 12 ] && break
	else
		echo "The system server restarted: ${server:-none} -> ${now:-none}"
		server=$now
		same=0
	fi
done
package_service
if adb shell dumpsys window | grep -q 'mCurrentFocus=.*Application Not Responding'; then
	echo 'An ANR dialog holds the focus, closing it'
	adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
	for i in $(seq 20); do
		adb shell dumpsys window | grep -q 'mCurrentFocus=.*Application Not Responding' || break
		sleep 0.5
	done
fi
adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'
# The runner fails the step on a line that fails; what is printed above only informs.
exit 0
