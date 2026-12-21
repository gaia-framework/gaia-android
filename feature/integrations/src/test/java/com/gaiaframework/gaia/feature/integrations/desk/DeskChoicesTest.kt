package com.gaiaframework.gaia.feature.integrations.desk

import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.validReview
import com.gaiaframework.gaia.feature.integrations.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskChoicesTest {
    private val address = "other@example.test"
    private val account = DeskAccount("google", "work", "Work", setOf("contacts.read"))
    private val contact =
        DeskEntry(
            id = "people/sam",
            title = "Sam",
            detail = "Choose me",
            email = "home@example.test",
            version = "v3",
            otherEmails = listOf(address, address.uppercase()),
        )

    @Test
    fun secondaryAddressKeepsItsOwnSourceAndVersionForAliasAndMail() {
        val selected = contact.addressOptions().last()
        assertEquals(2, contact.addressOptions().size)
        val repeatedAddress = contact.copy(detail = contact.email.orEmpty())
        val alternate = repeatedAddress.addressOptions().last()
        assertTrue(alternate.detail.isEmpty())
        val editor = DeskEditor(DeskInput("contact", "local", "", alias = "Dad"), search = DeskLookup(Lookup.ALIAS, account))
        val alias = editor.select(selected, Lookup.ALIAS).preparedInput()
        val original = requireNotNull(alias.recipientSources).single()
        assertEquals(contact.version, original.version)
        assertEquals(contact.id, original.id)
        assertEquals(account.id, original.providerAccountId)
        assertEquals(address, original.email)
        assertTrue(alias.validReview())
        assertFalse(alias.copy(email = contact.email).validReview())
        assertFalse(alias.copy(alias = null).validReview())
        assertFalse(alias.copy(provider = "google", providerAccountId = "work").validReview())
        val mail = DeskEditor(DeskInput("draft", "local", "Test"), search = DeskLookup(Lookup.PERSON, account))
        val draft = mail.select(selected, Lookup.PERSON).preparedInput()
        assertEquals(listOf(address), draft.to)
        assertEquals(listOf(original), draft.recipientSources)
        assertTrue(draft.validReview())
    }

    @Test
    fun contactValidationChecksDatesAndDuplicateAddressesWithoutPublishingPrivateFields() {
        val local =
            DeskInput(
                "contact",
                "local",
                "Sam",
                email = contact.email,
                otherEmails = listOf(address),
                relationship = "Friend",
                importantDate = "2028-02-29",
            )
        assertTrue(local.validReview())
        assertFalse(local.copy(importantDate = "2027-02-29").validReview())
        assertFalse(local.copy(otherEmails = listOf(requireNotNull(local.email).uppercase())).validReview())
        assertFalse(local.copy(otherEmails = (1..10).map { "sam$it@example.test" }).validReview())
        assertFalse(local.copy(provider = "google", providerAccountId = "work").validReview())
        val cloud = DeskEditor(local).changeAccount(account).preparedInput()
        assertNull(cloud.importantDate)
        assertNull(cloud.relationship)
        assertTrue(cloud.validReview())
    }

    @Test
    fun actionableProviderMessagesAreBoundToTheExpectedStatusAndCode() {
        fun issue(
            status: Int,
            code: String,
        ) = GaiaServiceException(status, code, "Private provider detail").deskIssue(DeskIssue.SEARCH)

        assertEquals(DeskIssue.DRIVE, issue(400, "desk_onedrive_license_required"))
        assertEquals(DeskIssue.PEOPLE, issue(403, "desk_google_people_disabled"))
        assertEquals(DeskIssue.DOCS, issue(403, "desk_google_docs_disabled"))
        assertEquals(DeskIssue.SEARCH, issue(502, "desk_google_docs_disabled"))
        assertEquals(DeskIssue.SEARCH, issue(403, "private_error"))
    }

    @Test
    fun mailUsesStructuredReplyAndStatusFlagsAndRechecksAfterActionSwitch() {
        val mail = contact.copy(kind = "mail", mailState = "read", canReply = false, detail = "Unread")
        val action = DeskInput("organize", "google", "Inbox", "work", action = "archive")
        assertEquals(R.string.desk_no_reply, mail.unavailableReason(Lookup.REPLY, action))
        assertNull(mail.unavailableReason(Lookup.MESSAGES, action))
        val selected = DeskEditor(action).select(mail, Lookup.MESSAGES)
        assertTrue(selected.blockedMessages.isEmpty())
        val read = selected.input.copy(action = "read")
        assertEquals(listOf(mail.id), selected.copy(input = read).blockedMessages)
        assertEquals(R.string.desk_no_drafts, mail.copy(mailState = "draft").unavailableReason(Lookup.MESSAGES, read))
        assertTrue(read.copy(ids = listOf("a", "b")).validReview())
        assertFalse(read.copy(ids = (1..11).map { it.toString() }).validReview())
        assertTrue(read.copy(kind = "summary", ids = listOf("a", "b"), action = null).validReview())
    }

    @Test
    fun documentHandoffOnlyUsesTheCompletedPrivateCopy() {
        val input =
            DeskInput(
                "document",
                "local",
                "Memo",
                body = "Report",
                format = "docx",
                replySubject = "Update",
                replyBody = "For review",
            )
        val id = "89da4be3-3c81-4367-9eb5-cbc4a761963b"
        val document = DeskItem(id, 1, "completed", "", "", input, listOf("Private"), "d".repeat(64))
        val draft = document.attachmentDraft()
        assertEquals(DeskInput("draft", "local", "Update", body = "For review", attachmentId = id), draft)
        val drive = account.copy(permissions = setOf("drive.create"))
        val privateAccount = DeskAccount("local", null, "Private")
        val revision = document.documentCopy(false)
        assertTrue(privateAccount.offers(revision))
        assertFalse(drive.offers(revision))
        assertFalse(privateAccount.offers(document.documentCopy(true)))
        assertTrue(drive.offers(document.documentCopy(true)))
        val cloud = DeskEditor(document.documentCopy(true)).changeAccount(drive).preparedInput()
        assertEquals(id, cloud.sourceDocumentId)
        assertEquals(input.body, cloud.body)
        assertEquals(input.format, cloud.format)
        assertNull(cloud.replySubject)
        assertNull(cloud.replyBody)
        assertFalse(cloud.copy(sourceDocumentId = "../other").validReview())
        assertTrue(runCatching { document.copy(status = "pending").attachmentDraft() }.isFailure)
    }
}
