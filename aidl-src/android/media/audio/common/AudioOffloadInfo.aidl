package android.media.audio.common;

@VintfStability
parcelable AudioOffloadInfo {
  android.media.audio.common.AudioConfigBase base;
  android.media.audio.common.AudioStreamType streamType = android.media.audio.common.AudioStreamType.SYS_RESERVED_DEFAULT;
  int bitRatePerSecond;
  long durationUs;
  boolean hasVideo;
  boolean isStreaming;
  int bitWidth;
  int offloadBufferSize;
  android.media.audio.common.AudioUsage usage = android.media.audio.common.AudioUsage.UNKNOWN;
  android.media.audio.common.AudioEncapsulationMode encapsulationMode = android.media.audio.common.AudioEncapsulationMode.NONE;
  int contentId;
  int syncId;
}


