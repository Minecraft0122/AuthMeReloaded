package fr.xephi.authme.platform;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests that dialogs wait for the cinematic resource pack, because the client's resource reload screen
 * would swallow a dialog opened before the pack finished loading.
 */
class PaperDialogGatingTest {

    @Test
    void opensImmediatelyWhenNoPackIsPending() {
        // given
        Player player = mockPlayer();
        List<String> opened = new ArrayList<>();

        // when
        boolean deferred = PaperDialogHelper.deferUntilPackLoaded(player, () -> opened.add("login"));

        // then
        assertThat(deferred, is(false));
        assertThat("The caller opens the dialog itself", opened.isEmpty(), is(true));
    }

    @Test
    void defersDialogUntilThePackOutcomeAndThenOpensIt() {
        // given
        Player player = mockPlayer();
        List<String> opened = new ArrayList<>();
        PaperDialogHelper.markPackPending(player);

        // when
        boolean deferred = PaperDialogHelper.deferUntilPackLoaded(player, () -> opened.add("login"));

        // then
        assertThat(deferred, is(true));
        assertThat(opened.isEmpty(), is(true));
        assertThat(PaperDialogHelper.isPackPending(player), is(true));

        // when
        PaperDialogHelper.releaseDeferred(player);

        // then
        assertThat(opened, contains("login"));
        assertThat(PaperDialogHelper.isPackPending(player), is(false));
        // A second release must not open the dialog again.
        PaperDialogHelper.releaseDeferred(player);
        assertThat(opened, contains("login"));
    }

    @Test
    void dropsDeferredDialogsWhenThePresentationEnds() {
        // given
        Player player = mockPlayer();
        List<String> opened = new ArrayList<>();
        PaperDialogHelper.markPackPending(player);
        PaperDialogHelper.deferUntilPackLoaded(player, () -> opened.add("login"));

        // when
        PaperDialogHelper.clearPresentation(player);

        // then
        assertThat(opened.isEmpty(), is(true));
        assertThat(PaperDialogHelper.isPackPending(player), is(false));
    }

    @Test
    void doesNotOpenDeferredDialogForAPlayerWhoLeft() {
        // given
        Player player = mockPlayer();
        List<String> opened = new ArrayList<>();
        PaperDialogHelper.markPackPending(player);
        PaperDialogHelper.deferUntilPackLoaded(player, () -> opened.add("login"));
        when(player.isOnline()).thenReturn(false);

        // when
        PaperDialogHelper.releaseDeferred(player);

        // then
        assertThat(opened.isEmpty(), is(true));
    }

    private static Player mockPlayer() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        return player;
    }
}
