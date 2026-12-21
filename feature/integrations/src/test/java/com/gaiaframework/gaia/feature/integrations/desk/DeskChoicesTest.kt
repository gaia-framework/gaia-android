package com.gaiaframework.gaia.feature.integrations.desk

import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.GoogleIntegrationAccount
import com.gaiaframework.gaia.core.model.GoogleIntegrationAccounts
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationAccount
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationAccounts
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.validReview
import com.gaiaframework.gaia.feature.integrations.GoogleIntegrationsState
import com.gaiaframework.gaia.feature.integrations.MicrosoftIntegrationsState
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
    fun firstSenderKeepsPrivateDraftRecipientsAndRequiresTheirAddressBook() {
        val selected = contact.addressOptions().last()
        val draft = DeskInput("draft", "local", "Subject", body = "Body")
        val prepared = DeskEditor(draft, search = DeskLookup(Lookup.PERSON, account)).select(selected, Lookup.PERSON).preparedInput()
        val sender = DeskAccount("microsoft", "home", "Home", setOf("outlook.send"))
        val send = DeskEditor(prepared.copy(kind = "send")).changeAccount(sender).preparedInput()
        val home = DeskHome(emptyList(), emptyList())
        assertTrue(send.validReview())
        assertEquals(listOf(address), send.to)
        assertEquals(prepared.recipientSources, send.recipientSources)
        assertTrue(listOf(sender, account).canReadSources(send, home))
        assertFalse(listOf(sender).canReadSources(send, home))
        val switched = DeskEditor(send).changeAccount(sender.copy(id = "another")).preparedInput()
        assertNull(switched.to)
        assertNull(switched.recipientSources)
    }

    @Test
    fun movingContactsBetweenRecipientFieldsKeepsProofsAndClearsRemoteAddressesOnAccountSwitch() {
        val mail = DeskInput("send", "google", "Subject", "work", "Body")
        val lookup = DeskLookup(Lookup.PERSON, account)
        val one = contact.copy(email = "Sam@EXAMPLE.test")
        val two = contact.copy(id = "alex", email = "Alex@EXAMPLE.test")
        val linked = DeskEditor(mail, search = lookup).select(one, Lookup.PERSON).copy(search = lookup).select(two, Lookup.PERSON)
        val edited =
            DeskEditor(
                linked.input.copy(
                    to = listOf(address),
                    cc = listOf(" Sam@example.test ", "sam@example.test"),
                    bcc = listOf("Alex@example.test"),
                ),
            )
        val prepared = edited.preparedInput()
        assertEquals(listOf(address), prepared.to)
        assertEquals(listOf(one.email, "sam@example.test"), prepared.cc)
        assertEquals(listOf(two.email), prepared.bcc)
        assertEquals(linked.input.recipientSources, prepared.recipientSources)
        assertTrue(prepared.validReview())
        assertFalse(emptyList<DeskAccount>().canReadSources(prepared, DeskHome(emptyList(), emptyList())))
        val updated = two.copy(version = "v4")
        val reselected = edited.copy(search = lookup).select(updated, Lookup.PERSON).preparedInput()
        assertEquals(prepared.to, reselected.to)
        assertEquals(prepared.bcc, reselected.bcc)
        assertEquals(updated.version, reselected.recipientSources?.last()?.version)
        val copied = edited.copy(search = lookup).select(one, Lookup.PERSON).preparedInput()
        assertEquals(prepared.to, copied.to)
        assertEquals(prepared.cc, copied.cc)
        val switched = edited.changeAccount(account.copy(id = "home")).preparedInput()
        assertEquals(listOf(address), switched.to)
        assertEquals(listOf("sam@example.test"), switched.cc)
        assertNull(switched.bcc)
        assertNull(switched.recipientSources)
    }

    @Test
    fun changingOrClearingTheThreadKeepsVerificationOnlyForAddressesStillUsed() {
        val source = DeskLookup(Lookup.PERSON, account)
        val person = contact.copy(id = "sam", email = "Sam@EXAMPLE.test")
        val other = contact.copy(id = "other", email = address)
        val thread = contact.copy(id = "thread", kind = "mail", email = "Sam@example.test", version = "thread-v1")
        for (provider in listOf("google", "microsoft")) {
            val mail = DeskInput("send", provider, "Subject", "work", "Body", bcc = listOf(address))
            val editor = DeskEditor(mail, search = source).select(person, Lookup.PERSON).copy(search = source).select(other, Lookup.PERSON)
            val original = editor.preparedInput()
            val proof = requireNotNull(original.recipientSources).first()
            val reply = DeskEditor(original).select(thread, Lookup.REPLY).preparedInput()
            assertEquals(listOf(proof), reply.recipientSources)
            assertEquals(listOf(person.email), reply.to)
            assertNull(reply.bcc)
            assertTrue(reply.validReview())
            val cleared = reply.clearSelection()
            assertNull(DeskEditor(cleared).preparedInput().recipientSources)
            val separate = DeskEditor(cleared.copy(cc = listOf(requireNotNull(thread.email)))).preparedInput()
            assertEquals(listOf(proof), separate.recipientSources)
            assertEquals(listOf(person.email), separate.cc)
            assertNull(separate.to)
        }
    }

    @Test
    fun gmailReplyKeepsTheSenderFirstAndUsesTheExactAddressFromTheSelectedContact() {
        val sender = contact.copy(id = "thread", email = "home@EXAMPLE.test", kind = "mail")
        val reply = DeskEditor(DeskInput("send", "google", "Subject", "work", "Body")).select(sender, Lookup.REPLY)
        val addresses = listOf(sender.email.orEmpty(), "Home@example.test", address)
        val edit = reply.copy(input = reply.input.copy(to = addresses), search = DeskLookup(Lookup.PERSON, account))
        val selected = edit.select(contact, Lookup.PERSON).preparedInput()
        assertEquals(listOf(contact.email, "Home@example.test", address), selected.to)
        val proof = requireNotNull(selected.recipientSources).single()
        assertEquals(contact.email, proof.email)
        assertEquals(contact.version, proof.version)
        assertEquals(sender.id, selected.resourceId)
        assertTrue(selected.validReview())
    }

    @Test
    fun privateNicknameStillRequiresTheLinkedAddressBookAndMatchingContactVersion() {
        val id = "89da4be3-3c81-4367-9eb5-cbc4a761963b"
        val digest = "f".repeat(64)
        val person = contact.addressOptions().last()
        val alias = DeskInput("contact", "local", "Sam", alias = "Dad").linkContact(person, account)
        val record = DeskItem(id, 1, "completed", "", "", alias, emptyList(), digest)
        val local = person.copy(id = id, version = digest)
        val home = DeskHome(listOf(record), listOf(local))
        val message = DeskEditor(newDeskInput("draft")).select(local, Lookup.PERSON).preparedInput()
        assertTrue(listOf(account).canReadSources(message, home))
        assertFalse(listOf(account.copy(id = "other")).canReadSources(message, home))
        assertFalse(listOf(account.copy(permissions = emptySet())).canReadSources(message, home))
        assertFalse(listOf(account).canReadSources(message, home.copy(items = listOf(record.copy(digest = "a".repeat(64))))))
        val unlinked = record.copy(input = alias.copy(recipientSources = null))
        assertTrue(emptyList<DeskAccount>().canReadSources(message, home.copy(items = listOf(unlinked))))
    }

    @Test
    fun switchingAccountsCannotConvertALinkedNicknameToAnUnverifiedAddress() {
        val editor = DeskEditor(DeskInput("contact", "local", "Sam", alias = "Sammy"), search = DeskLookup(Lookup.ALIAS, account))
        val linked = editor.select(contact.addressOptions().last(), Lookup.ALIAS)
        val connected = account.copy(permissions = setOf("contacts.write"))
        assertTrue(DeskAccount("local", null, "Private").offers(linked.input))
        assertFalse(connected.offers(linked.input))
        assertEquals(linked, linked.changeAccount(connected))
        val invalid = linked.input.copy(provider = "google", providerAccountId = "work", recipientSources = null)
        assertFalse(invalid.validReview())
    }

    @Test
    fun changingProviderAvailabilityKeepsTheChosenAccountWithoutTrustingStalePermissions() {
        val google =
            GoogleIntegrationAccount("same", "Work", grantedCapabilities = listOf("gmail.send"), enabledCapabilities = listOf("gmail.send"))
        val microsoft =
            MicrosoftIntegrationAccount(
                "same",
                "Home",
                grantedCapabilities = listOf("outlook.send"),
                enabledCapabilities = listOf("outlook.send"),
            )
        val first = GoogleIntegrationsState(accounts = GoogleIntegrationAccounts(listOf(google)))
        val second = MicrosoftIntegrationsState(accounts = MicrosoftIntegrationAccounts(listOf(microsoft)))
        val chosen = deskAccounts(first, second.copy(accountsRefreshRequired = true)).single()
        val message = newDeskInput("send").copy(provider = chosen.provider, providerAccountId = chosen.id)
        assertEquals(chosen, deskAccounts(first, second).single { it.accepts(message) })
        val afterFailure = deskAccounts(first.copy(accountsRefreshRequired = true), second)
        assertEquals("microsoft", afterFailure.single().provider)
        assertFalse(afterFailure.any { it.accepts(message) })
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
