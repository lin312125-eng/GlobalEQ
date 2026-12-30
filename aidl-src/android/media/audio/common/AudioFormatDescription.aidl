package android.media.audio.common;

@VintfStability
parcelable AudioFormatDescription {
  android.media.audio.common.AudioFormatType type = android.media.audio.common.AudioFormatType.DEFAULT;
  android.media.audio.common.PcmType pcm = android.media.audio.common.PcmType.DEFAULT;
  @utf8InCpp String encoding;
}


