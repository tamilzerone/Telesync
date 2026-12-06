package com.example

import com.example.data.export.ManualPdfBuilder
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets

class ManualPdfGeneratorTest {

    @Test
    fun generatesValidIllustratedUserManualPdf() {
        val drawableDir = listOf(
            File("src/main/res/drawable"),
            File("app/src/main/res/drawable")
        ).first { it.isDirectory }

        val images = ManualPdfBuilder.ManualImages(
            heroBannerJpeg = File(drawableDir, "img_schedule_hero.jpg").readBytes(),
            botSetupDiagramJpeg = File(drawableDir, "img_manual_bot_setup.jpg").readBytes(),
            widgetControlsDiagramJpeg = File(drawableDir, "img_manual_widget_controls.jpg").readBytes(),
            workflowDiagramJpeg = File(drawableDir, "img_manual_workflow.jpg").readBytes()
        )

        val pdfBytes = ManualPdfBuilder.buildManualPdf(images)
        val header = String(pdfBytes.copyOfRange(0, 8), StandardCharsets.ISO_8859_1)
        val pdfText = String(pdfBytes, StandardCharsets.ISO_8859_1)

        assertTrue("PDF must start with %PDF-1.4", header.startsWith("%PDF-1.4"))
        assertTrue("PDF must end with %%EOF", pdfText.trimEnd().endsWith("%%EOF"))
        assertTrue("PDF must contain 6 pages", pdfText.contains("/Count 6"))
        assertTrue("PDF must embed hero banner image", pdfText.contains("/ImHero"))
        assertTrue("PDF must embed bot setup diagram", pdfText.contains("/ImSetup"))
        assertTrue("PDF must embed widget diagram", pdfText.contains("/ImWidget"))
        assertTrue("PDF must embed workflow diagram", pdfText.contains("/ImWork"))
        assertTrue("PDF size should include embedded illustrations (> 80 KB)", pdfBytes.size > 80_000)

        // Write standalone downloadable copy to project root for immediate access
        val projectRoot = if (File("settings.gradle.kts").exists()) File(".") else File("..")
        val outFile = File(projectRoot, "TelePulse_User_Manual.pdf")
        outFile.writeBytes(pdfBytes)
        assertTrue("Standalone TelePulse_User_Manual.pdf should exist", outFile.exists() && outFile.length() == pdfBytes.size.toLong())
    }
}
