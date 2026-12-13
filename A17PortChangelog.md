# Android 17 port changelog

## a17port-2 (based on AospXpert canary 428)

- Removed the automatic SystemUI restart after boot (it could restart SystemUI on every boot when SystemUI wasn't in the Xposed scope).
- The in-app updater no longer installs upstream builds over the port.
- Fast/slow charging detection fixed (thresholds were read as 0, so every charger counted as fast; upstream bug).
- QQS brightness slider follows the current quick settings instance after configuration changes.
- "Show vibration icon" affects only the home status bar again, as before Android 17.
- No more "Incompatible" warning on every app start on non-Pixel Android 17 ROMs; it now appears only below Android 17.
- Smaller stability fixes; release packaging stops on errors and checks the signing certificate.

## a17port-1 (based on AospXpert canary 428)

- Android 17 support for SystemUI and framework hooks (status bar, quick settings, lockscreen, volume, gestures, screenshots, power keys); hooks for classes removed in Android 17 now fail safely instead of disabling whole feature groups.
- Compose quick settings: column/row counts, brightness slider in QQS, slider at bottom, hidden slider; slider settings apply without restarting SystemUI.
- Custom battery styles replace Android 17's Compose battery in the status bar and in the expanded-shade header; hidden status icons work again (also in the header).
- Network traffic indicator no longer crashes SystemUI on Android 17.
- App root access on Android 17 (`priv_app_36` SELinux rule shipped in the module).
- Crash hardening: callbacks outside Xposed hooks no longer take down SystemUI or system_server.
- Release builds can be signed with your own key (`tools/release.sh`, prompts for the password).
