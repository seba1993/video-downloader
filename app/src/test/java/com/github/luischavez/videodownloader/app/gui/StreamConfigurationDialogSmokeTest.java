package com.github.luischavez.videodownloader.app.gui;

import javax.swing.SwingUtilities;

public class StreamConfigurationDialogSmokeTest {

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            StreamConfigurationDialog dialog = new StreamConfigurationDialog(null);
            if (dialog.timeZoneComboBox.getItemCount() == 0) {
                throw new AssertionError("time zone list is empty");
            }
            if (dialog.dailySplitHourSpinner.isEnabled() || dialog.dailySplitMinuteSpinner.isEnabled()) {
                throw new AssertionError("daily split controls should start disabled");
            }
            dialog.recordingModeComboBox.setSelectedIndex(1);
            if (!dialog.dailySplitHourSpinner.isEnabled() || dialog.dailyResumeHourSpinner.isEnabled()) {
                throw new AssertionError("split mode must enable cut time only");
            }
            dialog.recordingModeComboBox.setSelectedIndex(2);
            if (!dialog.dailySplitHourSpinner.isEnabled() || !dialog.dailyResumeHourSpinner.isEnabled()) {
                throw new AssertionError("pause mode must enable cut and resume times");
            }
            dialog.recordingModeComboBox.setSelectedIndex(0);
            if (dialog.dailySplitHourSpinner.isEnabled() || dialog.dailyResumeHourSpinner.isEnabled()) {
                throw new AssertionError("continuous mode must disable both times");
            }
            if (args.length == 1) {
                dialog.recordingModeComboBox.setSelectedIndex(2);
                dialog.scheduleCheckBox.setSelected(true);
                dialog.pack();
                java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(
                        dialog.getWidth(), dialog.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
                java.awt.Graphics2D graphics = image.createGraphics();
                dialog.getRootPane().printAll(graphics);
                graphics.dispose();
                try {
                    javax.imageio.ImageIO.write(image, "png", new java.io.File(args[0]));
                } catch (java.io.IOException ex) {
                    throw new RuntimeException(ex);
                }
            }
            dialog.dispose();
        });

        java.lang.System.out.println("StreamConfigurationDialogSmokeTest passed");
        java.lang.System.exit(0);
    }
}
