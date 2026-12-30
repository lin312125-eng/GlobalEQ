package android.media.audio.common;

@VintfStability
parcelable Spatialization {
  @Backing(type="byte") @VintfStability
  enum Level {
    NONE = 0,
    MULTICHANNEL = 1,
    BED_PLUS_OBJECTS = 2,
  }
  @Backing(type="byte") @VintfStability
  enum Mode {
    BINAURAL = 0,
    TRANSAURAL = 1,
  }
}


