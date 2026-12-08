package org.cloudburstmc.protocol.bedrock.data.camera;

/**
 * Camera fade instruction as it was before bedrock-protocol 1.26.70, with the same members, kept so that
 * plugins built against it still load and run. {@link #toInstruction()} gives the current form.
 */
@Deprecated
public class CameraFadeInstruction {
    private TimeOption time;
    private ColorOption color;

    public CameraFadeInstruction() {
    }

    public CameraFadeInstruction(TimeOption time, ColorOption color) {
        this.time = time;
        this.color = color;
    }

    public org.cloudburstmc.protocol.bedrock.data.camera.instruction.CameraFadeInstruction toInstruction() {
        var fade = new org.cloudburstmc.protocol.bedrock.data.camera.instruction.CameraFadeInstruction();
        if (time != null) {
            var option = new org.cloudburstmc.protocol.bedrock.data.camera.instruction.TimeOption();
            option.setFadeInTime(time.getFadeInTime());
            option.setHoldTime(time.getHoldTime());
            option.setFadeOutTime(time.getFadeOutTime());
            fade.setTime(option);
        }
        if (color != null) {
            var option = new org.cloudburstmc.protocol.bedrock.data.camera.instruction.ColorOption();
            option.setRed(color.getRed());
            option.setGreen(color.getGreen());
            option.setBlue(color.getBlue());
            fade.setColor(option);
        }
        return fade;
    }

    public TimeOption getTime() {
        return time;
    }

    public ColorOption getColor() {
        return color;
    }

    public void setTime(TimeOption time) {
        this.time = time;
    }

    public void setColor(ColorOption color) {
        this.color = color;
    }

    @Deprecated
    public static class TimeOption {
        private final float fadeInTime;
        private final float holdTime;
        private final float fadeOutTime;

        public TimeOption(float fadeInTime, float holdTime, float fadeOutTime) {
            this.fadeInTime = fadeInTime;
            this.holdTime = holdTime;
            this.fadeOutTime = fadeOutTime;
        }

        public float getFadeInTime() {
            return fadeInTime;
        }

        public float getHoldTime() {
            return holdTime;
        }

        public float getFadeOutTime() {
            return fadeOutTime;
        }
    }

    @Deprecated
    public static class ColorOption {
        private final float red;
        private final float green;
        private final float blue;

        public ColorOption(float red, float green, float blue) {
            this.red = red;
            this.green = green;
            this.blue = blue;
        }

        public float getRed() {
            return red;
        }

        public float getGreen() {
            return green;
        }

        public float getBlue() {
            return blue;
        }
    }
}
