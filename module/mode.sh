#!/system/bin/sh
# GlobalEQ mode switch: low (摘除音效链，原厂音效直通) / normal (恢复 GlobalEQ 处理)
# 实现：把目标音频配置复制到中转目录 /data/local/tmp/globaleq_run 并 chcon 后
# bind 挂载到系统路径，再重启 audioserver 使其重新读取配置。
MODDIR=/data/adb/modules/globaleq
STAGE=/data/local/tmp/globaleq_run
MODE_FILE=/data/vendor/audio/globaleq.mode
LOG=$MODDIR/mode.log
M="$1"
[ "$M" = "low" ] || [ "$M" = "normal" ] || { echo "usage: mode.sh low|normal"; exit 2; }

# 先卸掉旧的绑定：本机内核不支持在已有文件 bind-mount 上直接叠加（会 ENOENT）
for t in /vendor/etc/audio/sku_kalama/audio_effects.xml /vendor/etc/audio/sku_kalama/audio_effects.conf /system/etc/audio_effects.xml; do
  i=0
  while grep -q " $t " /proc/mounts && [ $i -lt 10 ]; do umount "$t" 2>/dev/null || break; i=$((i+1)); done
done

# clean stale stage (may carry bind shadows from previous switch)
for f in "$STAGE/audio_effects.xml" "$STAGE/audio_effects.conf" "$STAGE/audio_effects.system.xml"; do
  i=0
  while grep -q " $f " /proc/mounts && [ $i -lt 5 ]; do umount "$f" 2>/dev/null || break; i=$((i+1)); done
done
rm -rf "$STAGE"
mkdir -p "$STAGE"

if [ "$M" = "low" ]; then
  cp -f "$MODDIR/stock/audio_effects.xml" "$STAGE/audio_effects.xml"
  cp -f "$MODDIR/stock/audio_effects.conf" "$STAGE/audio_effects.conf"
  cp -f "$MODDIR/stock/audio_effects.system.xml" "$STAGE/audio_effects.system.xml"
else
  cp -f "$MODDIR/vendor/etc/audio/sku_kalama/audio_effects.xml" "$STAGE/audio_effects.xml"
  cp -f "$MODDIR/vendor/etc/audio/sku_kalama/audio_effects.conf" "$STAGE/audio_effects.conf"
  cp -f "$MODDIR/system/etc/audio_effects.xml" "$STAGE/audio_effects.system.xml"
fi
chmod 644 "$STAGE/audio_effects.xml" "$STAGE/audio_effects.conf" "$STAGE/audio_effects.system.xml"
chcon u:object_r:vendor_configs_file:s0 "$STAGE/audio_effects.xml" "$STAGE/audio_effects.conf" 2>/dev/null
chcon u:object_r:system_file:s0 "$STAGE/audio_effects.system.xml" 2>/dev/null

if mount --bind "$STAGE/audio_effects.xml" /vendor/etc/audio/sku_kalama/audio_effects.xml; then echo "ok bind xml ($M)" >> "$LOG"; else echo "FAIL bind xml ($M)" >> "$LOG"; fi
if mount --bind "$STAGE/audio_effects.conf" /vendor/etc/audio/sku_kalama/audio_effects.conf; then echo "ok bind conf ($M)" >> "$LOG"; else echo "FAIL bind conf ($M)" >> "$LOG"; fi
if mount --bind "$STAGE/audio_effects.system.xml" /system/etc/audio_effects.xml; then echo "ok bind sys ($M)" >> "$LOG"; else echo "FAIL bind sys ($M)" >> "$LOG"; fi

echo "$M" > "$MODE_FILE"
chmod 666 "$MODE_FILE" 2>/dev/null
chcon u:object_r:vendor_audio_data_file:s0 "$MODE_FILE" 2>/dev/null

echo "switch $M $(date)" >> "$LOG"
killall audioserver 2>/dev/null
exit 0