package com.archiekuo.localmusic

/** LAME MP3 編碼（原始碼在 app/src/main/cpp，LGPL）。一次只能有一個編碼在進行。 */
object LameEncoder {
    init {
        System.loadLibrary("lame")
    }

    external fun init(inSamplerate: Int, outChannel: Int, outSamplerate: Int, outBitrate: Int, quality: Int)
    external fun encode(bufferL: ShortArray, bufferR: ShortArray, samples: Int, mp3buf: ByteArray): Int
    external fun flush(mp3buf: ByteArray): Int
    external fun close()
    external fun getVersionString(): String
}
