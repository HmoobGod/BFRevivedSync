#!/usr/bin/env bash
set -euo pipefail

[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
adb root
adb wait-for-device
[[ "$(adb shell id -u | tr -d '\r')" == 0 ]]
# App and WebView renderer UIDs may use loopback only. The adb transport stays up.
for firewall in iptables ip6tables; do
    adb shell "$firewall -w -I OUTPUT ! -o lo -m owner --uid-owner 10000-99999 -j REJECT"
    adb shell "$firewall -w -C OUTPUT ! -o lo -m owner --uid-owner 10000-99999 -j REJECT"
done
adb shell getprop ro.build.version.sdk
adb shell dumpsys webviewupdate | sed -n '/Current WebView package/p'
