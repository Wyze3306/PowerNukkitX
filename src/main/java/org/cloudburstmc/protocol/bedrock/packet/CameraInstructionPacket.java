package org.cloudburstmc.protocol.bedrock.packet;

import org.cloudburstmc.protocol.bedrock.data.camera.CameraFadeInstruction;
import org.cloudburstmc.protocol.bedrock.data.camera.CameraSetInstruction;
import org.cloudburstmc.protocol.bedrock.data.camera.instruction.CameraInstruction;
import org.cloudburstmc.protocol.common.PacketSignal;
import org.cloudburstmc.protocol.common.util.OptionalBoolean;

/**
 * Replaces bedrock-protocol's own class in the PowerNukkitX jar: same packet and same current API
 * ({@link #getCameraInstruction()}), plus the setters of the API before 1.26.70 that plugins built against it call
 * ({@code setSetInstruction}, {@code setFadeInstruction}, {@code setClear}...). They write into the current
 * instruction when the packet is encoded, so an old instruction changed after being set is still sent as it is.
 */
public class CameraInstructionPacket implements BedrockPacket {
    private CameraInstruction cameraInstruction = new CameraInstruction();
    private CameraSetInstruction legacySet;
    private CameraFadeInstruction legacyFade;

    @Override
    public PacketSignal handle(BedrockPacketHandler handler) {
        return handler.handle(this);
    }

    @Override
    public BedrockPacketType getPacketType() {
        return BedrockPacketType.CAMERA_INSTRUCTION;
    }

    public CameraInstruction getCameraInstruction() {
        if (legacySet != null) {
            cameraInstruction.setSet(legacySet.toInstruction());
        }
        if (legacyFade != null) {
            cameraInstruction.setFade(legacyFade.toInstruction());
        }
        return cameraInstruction;
    }

    public void setCameraInstruction(CameraInstruction cameraInstruction) {
        this.cameraInstruction = cameraInstruction;
        this.legacySet = null;
        this.legacyFade = null;
    }

    @Deprecated
    public CameraSetInstruction getSetInstruction() {
        return legacySet;
    }

    @Deprecated
    public void setSetInstruction(CameraSetInstruction setInstruction) {
        this.legacySet = setInstruction;
        if (setInstruction == null) {
            cameraInstruction.setSet(null);
        }
    }

    @Deprecated
    public CameraFadeInstruction getFadeInstruction() {
        return legacyFade;
    }

    @Deprecated
    public void setFadeInstruction(CameraFadeInstruction fadeInstruction) {
        this.legacyFade = fadeInstruction;
        if (fadeInstruction == null) {
            cameraInstruction.setFade(null);
        }
    }

    @Deprecated
    public OptionalBoolean getClear() {
        return cameraInstruction.getClear();
    }

    @Deprecated
    public void setClear(OptionalBoolean clear) {
        cameraInstruction.setClear(clear);
    }

    @Deprecated
    public void setClear(boolean clear) {
        cameraInstruction.setClear(OptionalBoolean.of(clear));
    }

    @Deprecated
    public OptionalBoolean getRemoveTarget() {
        return cameraInstruction.getRemoveTarget();
    }

    @Deprecated
    public void setRemoveTarget(OptionalBoolean removeTarget) {
        cameraInstruction.setRemoveTarget(removeTarget);
    }

    @Deprecated
    public OptionalBoolean getDetachFromEntity() {
        return cameraInstruction.getDetachFromEntity();
    }

    @Deprecated
    public void setDetachFromEntity(OptionalBoolean detachFromEntity) {
        cameraInstruction.setDetachFromEntity(detachFromEntity);
    }

    @Override
    public CameraInstructionPacket clone() {
        try {
            return (CameraInstructionPacket) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    @Override
    public String toString() {
        return "CameraInstructionPacket(cameraInstruction=" + getCameraInstruction() + ")";
    }
}
