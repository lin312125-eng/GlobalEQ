#!/system/bin/sh
# GlobalEQ KernelSU module post-fs-data
# Self bind-mounting (this device's KernelSU does not auto-mount module files).
# Idempotent: any previous GlobalEQ bind mounts are removed first so the
# stock vendor files are visible and the overlay is always rebuilt from stock.
MODDIR=${0%/*}
CONF=/data/vendor/audio/globaleq.conf
DIR=/data/vendor/audio
MODE_FILE=$DIR/globaleq.mode
STAGE=/data/local/tmp/globaleq_run
LOG=$MODDIR/boot.log

echo "GlobalEQ boot $(date)" > "$LOG"

# 0) drop previous bind mounts (if any)
for t in /vendor/lib64/soundfx /vendor/etc/audio/sku_kalama/audio_effects.xml \
         /vendor/etc/audio/sku_kalama/audio_effects.conf /system/etc/audio_effects.xml; do
    i=0
    while grep -q " $t " /proc/mounts && [ $i -lt 5 ]; do
        umount "$t" 2>>"$LOG" && echo "ok: umount old $t" >> "$LOG" || break
        i=$((i+1))
    done
done

# SELinux labels for our library source
chcon u:object_r:vendor_file:s0 "$MODDIR/vendor/lib64/soundfx/libglobaleq.so" 2>/dev/null

# 1) overlay /vendor/lib64/soundfx : full copy of stock dir + our library
W=$MODDIR/work/soundfx
rm -rf "$W"
mkdir -p "$W"
if [ -d /vendor/lib64/soundfx ]; then
    cp -af /vendor/lib64/soundfx/. "$W"/ 2>>"$LOG"
    cp -f "$MODDIR/vendor/lib64/soundfx/libglobaleq.so" "$W/libglobaleq.so"
    chmod 644 "$W/libglobaleq.so"
    chcon -R u:object_r:vendor_file:s0 "$W" 2>/dev/null
    if mount --bind "$W" /vendor/lib64/soundfx; then echo "ok: soundfx bind" >> "$LOG"; else echo "FAIL: soundfx bind" >> "$LOG"; fi
else
    echo "FAIL: /vendor/lib64/soundfx missing" >> "$LOG"
fi

# 2) stage audio_effects configs outside the module dir, then bind over stock ones
#    (respect low-latency mode: low = stock configs without GlobalEQ)
rm -rf "$STAGE"
mkdir -p "$STAGE"
MODE=$(cat "$MODE_FILE" 2>/dev/null)
if [ "$MODE" = "low" ]; then
    cp -f "$MODDIR/stock/audio_effects.xml" "$STAGE/audio_effects.xml"
    cp -f "$MODDIR/stock/audio_effects.conf" "$STAGE/audio_effects.conf"
    cp -f "$MODDIR/stock/audio_effects.system.xml" "$STAGE/audio_effects.system.xml"
    echo "mode: low (GlobalEQ detached)" >> "$LOG"
else
    MODE=normal
    cp -f "$MODDIR/vendor/etc/audio/sku_kalama/audio_effects.xml" "$STAGE/audio_effects.xml"
    cp -f "$MODDIR/vendor/etc/audio/sku_kalama/audio_effects.conf" "$STAGE/audio_effects.conf"
    cp -f "$MODDIR/system/etc/audio_effects.xml" "$STAGE/audio_effects.system.xml"
    echo "mode: normal (GlobalEQ attached)" >> "$LOG"
fi
chmod 644 "$STAGE/audio_effects.xml" "$STAGE/audio_effects.conf" "$STAGE/audio_effects.system.xml"
chcon u:object_r:vendor_configs_file:s0 "$STAGE/audio_effects.xml" "$STAGE/audio_effects.conf" 2>/dev/null
chcon u:object_r:system_file:s0 "$STAGE/audio_effects.system.xml" 2>/dev/null
if mount --bind "$STAGE/audio_effects.xml" /vendor/etc/audio/sku_kalama/audio_effects.xml; then echo "ok: vendor xml bind" >> "$LOG"; else echo "FAIL: vendor xml bind" >> "$LOG"; fi
if mount --bind "$STAGE/audio_effects.conf" /vendor/etc/audio/sku_kalama/audio_effects.conf; then echo "ok: vendor conf bind" >> "$LOG"; else echo "FAIL: vendor conf bind" >> "$LOG"; fi
if mount --bind "$STAGE/audio_effects.system.xml" /system/etc/audio_effects.xml; then echo "ok: system xml bind" >> "$LOG"; else echo "FAIL: system xml bind" >> "$LOG"; fi

# 3) config file defaults
[ -d "$DIR" ] || mkdir -p "$DIR"
if [ ! -f "$CONF" ]; then
cat > "$CONF" <<'EOF'
# GlobalEQ config: gains in dB
enabled=1
limiter=1
limit_db=-0.9
preamp=0.0
low_shelf=0.0
high_shelf=0.0
balance=0.0
band0=0.0
band1=0.0
band2=0.0
band3=0.0
band4=0.0
band5=0.0
band6=0.0
band7=0.0
band8=0.0
band9=0.0
EOF
fi
chmod 666 "$CONF" 2>/dev/null
chcon u:object_r:vendor_audio_data_file:s0 "$CONF" 2>/dev/null
exit 0