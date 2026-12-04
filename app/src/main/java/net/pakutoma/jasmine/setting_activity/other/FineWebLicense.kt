package net.pakutoma.jasmine.setting_activity.other

import android.content.Context
import de.psdev.licensesdialog.licenses.License

class FineWebLicense : License() {
    override fun getName(): String = "Open Data Commons Attribution License v1.0 (ODC-By)"

    override fun readSummaryTextFromResources(context: Context?): String =
        """
        FineWeb English corpus (HuggingFaceFW)
        Licensed under the Open Data Commons Attribution License v1.0 (ODC-By).
        Used for word frequency and casing calibration of Jasmine's bundled English dictionary.
        """.trimIndent()

    override fun readFullTextFromResources(context: Context?): String =
        """
        Open Data Commons Attribution License (ODC-By) v1.0

        This dictionary incorporates word frequency statistics derived from the
        FineWeb dataset (HuggingFaceFW, https://huggingface.co/datasets/HuggingFaceFW/fineweb),
        made available under the Open Data Commons Attribution License v1.0 (ODC-By):

            https://opendatacommons.org/licenses/by/1-0/

        You are free to share, create, and adapt the database as long as you
        attribute any public use of the database, or works produced from the
        database, in the manner specified in the license.
        """.trimIndent()

    override fun getVersion(): String = "1.0"

    override fun getUrl(): String = "https://huggingface.co/datasets/HuggingFaceFW/fineweb"
}
