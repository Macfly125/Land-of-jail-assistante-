package com.landsofjail.assistant.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AllianceAnnouncementSecurityTest {
    private fun readProjectFile(relativePath: String): String {
        val candidates = listOf(
            File(relativePath),
            File("android/$relativePath"),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.isFile }?.readText()
            ?: error("Cannot locate $relativePath for alliance security audit")
    }

    @Test
    fun migrationRestrictsOfficerMessagesAndMemberInboxToTheirOwners() {
        val migration = readProjectFile(
            "supabase/migrations/20261204090600_secure_officer_messages_and_member_inbox.sql"
        )

        assertTrue(migration.contains("m.game_rank in ('R4', 'R5')"))
        assertTrue(migration.contains("recipient_user_id = (select auth.uid())"))
        assertTrue(migration.contains("alter table public.alliance_member_notifications enable row level security"))
        assertTrue(migration.contains("revoke all on public.alliance_member_notifications from anon, authenticated"))
        assertTrue(migration.contains("grant update (read_at) on public.alliance_member_notifications to authenticated"))
        assertTrue(migration.contains("with check ("))
        assertTrue(migration.contains("m.user_id = (select auth.uid())"))
    }

    @Test
    fun announcementBroadcastUsesServerDerivedAllianceRecipients() {
        val migration = readProjectFile(
            "supabase/migrations/20261204090600_secure_officer_messages_and_member_inbox.sql"
        )

        assertTrue(migration.contains("if coalesce(p_send_to_all, false) then"))
        assertTrue(migration.contains("from public.alliance_members m"))
        assertTrue(migration.contains("where m.alliance_id = p_alliance_id"))
        assertTrue(migration.contains("m.user_id, v_message_id"))
        assertTrue(migration.contains("Only R4 and R5 members can publish alliance announcements"))
        assertTrue(migration.contains("Only the current R5 can pin an alliance announcement"))
    }

    @Test
    fun androidKeepsOfficerComposerSeparateFromMemberInbox() {
        val app = readProjectFile(
            "app/src/main/java/com/landsofjail/assistant/ui/LandsOfJailApp.kt"
        )
        val officerHeading = app.lastIndexOf("Messages importants · R4 / R5")
        val inboxHeading = app.lastIndexOf("Boîte de réception de l'alliance")

        assertTrue("Officer composer must exist", officerHeading >= 0)
        assertTrue("Member inbox must exist", inboxHeading > officerHeading)
        assertTrue(app.contains("cloudMyRank == \"R4\" || cloudMyRank == \"R5\""))
        assertTrue(app.contains("fetchAllianceMemberNotifications(linkedAllianceId)"))
        assertTrue(app.contains("markAllianceNotificationRead(notification.id)"))
        assertTrue(app.contains("Diffuser à tous les membres"))
    }
}
