#!/system/bin/sh
here=${0%/*}
case "$here" in /*) ;; *) here=$(pwd)/$here ;; esac
exec sh "$here/legacy-restore.sh" --verify
