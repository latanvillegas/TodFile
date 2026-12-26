package com.example.core.fs

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalAudioArtworkReaderTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test fun id3Formats() = LocalAudioArtworkReaderRegression.id3Variants(temp.root.toPath())
    @Test fun wavAiffFlac() = LocalAudioArtworkReaderRegression.waveAndFlac(temp.root.toPath())
    @Test fun mp4VorbisOpus() = LocalAudioArtworkReaderRegression.mp4AndOgg(temp.root.toPath())
    @Test fun wmaArtwork() = LocalAudioArtworkReaderRegression.wma(temp.root.toPath())
    @Test fun malformedAndAlternateVersions() = LocalAudioArtworkReaderRegression.boundariesAndVariants(temp.root.toPath())
}
