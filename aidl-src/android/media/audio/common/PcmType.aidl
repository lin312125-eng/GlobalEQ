package android.media.audio.common;

@Backing(type="byte")
@VintfStability
enum PcmType {
  DEFAULT = 0,
  INT_16_BIT = 1,
  INT_32_BIT = 2,
  FIXED_Q_8_24 = 3,
  FLOAT_32_BIT = 4,
  INT_24_BIT = 5,
  UINT_8_BIT = 6,
}


