package com.winlator.cmod.bigpicture.steamgrid;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LocalArtworkLookupTest {
    @Test public void recognizesPunctuationAndJoinedWords() {
        assertEquals(100, LocalArtworkLookup.matchScore("Cyberpunk2077", "Cyberpunk 2077"));
        assertEquals(100, LocalArtworkLookup.matchScore("Resident Evil: Revelations", "Resident Evil Revelations"));
        assertEquals(100, LocalArtworkLookup.matchScore("Pokémon", "Pokemon"));
        assertEquals(95, LocalArtworkLookup.matchScore("Baldurs Gate 3", "Baldur's Gate III"));
    }

    @Test public void rejectsUnrelatedEditionsAndSequels() {
        assertEquals(0, LocalArtworkLookup.matchScore("Fallout 4", "Fallout 3"));
        assertEquals(0, LocalArtworkLookup.matchScore("Final Fantasy VII", "Final Fantasy VIII"));
        assertEquals(0, LocalArtworkLookup.matchScore("Baldurs Gate 3", "Baldurs Gate 3 Toolkit"));
        assertEquals(0, LocalArtworkLookup.matchScore("Resident Evil 2", "Resident Evil 2 Demo"));
        assertEquals(0, LocalArtworkLookup.matchScore("", "Game"));
    }

    @Test public void prefersProperPortraitToLandscapeArt() {
        assertTrue(LocalArtworkLookup.rank(660, 930, 5, "alternate", false, 2.0) >
                LocalArtworkLookup.rank(920, 430, 5, "alternate", false, 2.0));
    }

    @Test public void favorsHighResolutionAndCommunityScore() {
        assertTrue(LocalArtworkLookup.rank(1600, 800, 8, "", true, 2.0) >
                LocalArtworkLookup.rank(460, 230, 8, "", true, 2.0));
        assertTrue(LocalArtworkLookup.rank(1600, 800, 20, "", true, 2.0) >
                LocalArtworkLookup.rank(1600, 800, -2, "", true, 2.0));
    }
}
