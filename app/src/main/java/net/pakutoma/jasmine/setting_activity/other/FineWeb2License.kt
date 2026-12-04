package net.pakutoma.jasmine.setting_activity.other

import android.content.Context
import de.psdev.licensesdialog.licenses.License

class FineWeb2License : License() {
    override fun getName(): String = "Open Data Commons Attribution License v1.0 (ODC-By)"

    override fun readSummaryTextFromResources(context: Context?): String =
        """
        FineWeb-2 Japanese corpus (HuggingFaceFW)
        Licensed under the Open Data Commons Attribution License v1.0 (ODC-By).
        Used for extension dictionary cost calibration and Jasmine conversion statistical tables / model training.
        """.trimIndent()

    override fun readFullTextFromResources(context: Context?): String =
        """
        Open Data Commons Attribution License (ODC-By) v1.0

        This application and its extension dictionaries / Jasmine conversion models incorporate
        information derived from the FineWeb-2 dataset (HuggingFaceFW,
        https://huggingface.co/datasets/HuggingFaceFW/fineweb-2), made available under the
        Open Data Commons Attribution License v1.0 (ODC-By):

            https://opendatacommons.org/licenses/by/1-0/

        Use of data derived from FineWeb-2 is also subject to Common Crawl's Terms of Use:

            https://commoncrawl.org/terms-of-use

        You are free to share, create, and adapt the database as long as you
        attribute any public use of the database, or works produced from the
        database, in the manner specified in the license.
        """.trimIndent()

    override fun getVersion(): String = "1.0"

    override fun getUrl(): String = "https://huggingface.co/datasets/HuggingFaceFW/fineweb-2"
}
