package android.media.audio.common;

@VintfStability
union AudioChannelLayout {
  int none = 0;
  int invalid = 1;
  int indexMask = 2;
  int layoutMask = 3;
  int voiceMask = 4;
  int acnMask = 5;

  @VintfStability
  parcelable Ambisonics {
    @Backing(type="byte") @VintfStability
    enum SourceLayout {
      FULL_SPHERE = 0,
      HORIZONTAL = 1,
    }
  }
}


