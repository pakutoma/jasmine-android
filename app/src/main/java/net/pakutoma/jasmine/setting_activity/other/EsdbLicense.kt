package net.pakutoma.jasmine.setting_activity.other

import android.content.Context
import de.psdev.licensesdialog.licenses.License

class EsdbLicense : License() {
    override fun getName(): String = "English Speller Database (ESDB) License (MIT-like)"

    override fun readSummaryTextFromResources(context: Context?): String =
        """
        English Speller Database (ESDB, rel-2026.02.25)
        Copyright 2000-2026 by Kevin Atkinson
        Used as the English vocabulary source (en_US-large.txt, with Hunspell NOSUGGEST entries excluded)
        for Jasmine's bundled English dictionary.
        """.trimIndent()

    override fun readFullTextFromResources(context: Context?): String =
        """
        Copyright 2000-2026 by Kevin Atkinson

        Permission to use, copy, modify, distribute, and sell any part of the English
        Speller Database (ESDB, previously known as SCOWLv2), or word lists
        created from it, is hereby granted without fee, provided that the above
        copyright notice appears in all copies and that both the above copyright
        notice and this notice appear in supporting documentation.  Kevin Atkinson
        makes no representations about the suitability of this database for any
        purpose.  It is provided "as is" without express or implied warranty.

        ESDB is derived from many sources, most of which are in the Public Domain.
        The primary source of words for ESDB comes from 12dicts and ENABLE2K
        (Public Domain; special credit to Alan Beale).
        """.trimIndent()

    override fun getVersion(): String = "2026.02.25"

    override fun getUrl(): String = "https://wordlist.aspell.net/"
}
