package org.powernukkitx.network.protocol.legacy;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.cloudburstmc.math.vector.Vector2f;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodecHelper;
import org.cloudburstmc.protocol.bedrock.codec.v2225.Bedrock_v2225;
import org.cloudburstmc.protocol.bedrock.codec.v2259.Bedrock_v2259;
import org.cloudburstmc.protocol.bedrock.data.EncodingSettings;
import org.cloudburstmc.protocol.bedrock.data.camera.CameraFadeInstruction;
import org.cloudburstmc.protocol.bedrock.data.camera.CameraSetInstruction;
import org.cloudburstmc.protocol.bedrock.data.camera.EasingFunction;
import org.cloudburstmc.protocol.bedrock.data.camera.EasingType;
import org.cloudburstmc.protocol.bedrock.data.camera.instruction.CameraInstruction;
import org.cloudburstmc.protocol.bedrock.packet.CameraInstructionPacket;
import org.cloudburstmc.protocol.common.util.OptionalBoolean;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.powernukkitx.ServerMockFixture;
import org.powernukkitx.utils.DefaultCameraPresets;

/**
 * Plugins built before 1.26.70 (LinesiaCore) still use the old camera API: what they build must reach both
 * the 1.26.70 and the 1.26.60 clients unchanged.
 */
class CameraApiCompatTest {

    @BeforeAll
    static void setup() {
        ServerMockFixture.boot();
    }

    @Test
    void oldSetInstructionIsSentToBothVersions() {
        for (BedrockCodec[] codecs : new BedrockCodec[][]{
                {Bedrock_v2259.CODEC, Bedrock_v2259.CODEC},
                {LegacyCodec_v2225.CODEC, Bedrock_v2225.CODEC}}) {
            CameraInstructionPacket packet = new CameraInstructionPacket();
            packet.setSetInstruction(CameraSetInstruction.builder()
                    .preset(DefaultCameraPresets.getDefinition("minecraft:free"))
                    .ease(new CameraSetInstruction.EaseOption(EasingType.EASE_IN_OUT_SINE, 2.5f))
                    .pos(Vector3f.from(10.5f, 80f, -3f))
                    .rot(Vector2f.from(15f, 90f))
                    .build());

            CameraInstruction decoded = roundTrip(packet, codecs[0], codecs[1]).getCameraInstruction();
            Assertions.assertEquals("minecraft:free", decoded.getSet().getPreset().getIdentifier());
            Assertions.assertEquals(EasingFunction.IN_OUT_SINE, decoded.getSet().getEase().getType());
            Assertions.assertEquals(2.5f, decoded.getSet().getEase().getTime());
            Assertions.assertEquals(Vector3f.from(10.5f, 80f, -3f), decoded.getSet().getPos().getPos());
            Assertions.assertEquals(15f, decoded.getSet().getRot().getX());
            Assertions.assertEquals(90f, decoded.getSet().getRot().getY());
        }
    }

    @Test
    void oldFadeAndClearAreSent() {
        CameraInstructionPacket packet = new CameraInstructionPacket();
        packet.setFadeInstruction(new CameraFadeInstruction(
                new CameraFadeInstruction.TimeOption(0.5f, 1f, 0.75f),
                new CameraFadeInstruction.ColorOption(255f, 128f, 0f)));
        packet.setClear(OptionalBoolean.of(true));

        CameraInstruction decoded = roundTrip(packet, LegacyCodec_v2225.CODEC, Bedrock_v2225.CODEC).getCameraInstruction();
        Assertions.assertEquals(0.5f, decoded.getFade().getTime().getFadeInTime());
        Assertions.assertEquals(1f, decoded.getFade().getTime().getHoldTime());
        Assertions.assertEquals(0.75f, decoded.getFade().getTime().getFadeOutTime());
        Assertions.assertEquals(255f, decoded.getFade().getColor().getRed(), 0.01f);
        Assertions.assertEquals(128f, decoded.getFade().getColor().getGreen(), 0.01f);
        Assertions.assertEquals(0f, decoded.getFade().getColor().getBlue(), 0.01f);
        Assertions.assertEquals(OptionalBoolean.of(true), decoded.getClear());
    }

    @Test
    void oldInstructionChangedAfterBeingSetIsSentAsItIs() {
        CameraSetInstruction set = CameraSetInstruction.builder()
                .preset(DefaultCameraPresets.getDefinition("minecraft:free"))
                .pos(Vector3f.from(1, 2, 3))
                .build();
        CameraInstructionPacket packet = new CameraInstructionPacket();
        packet.setSetInstruction(set);
        set.setPos(Vector3f.from(4, 5, 6));

        CameraInstruction decoded = roundTrip(packet, Bedrock_v2259.CODEC, Bedrock_v2259.CODEC).getCameraInstruction();
        Assertions.assertEquals(Vector3f.from(4, 5, 6), decoded.getSet().getPos().getPos());
    }

    private static CameraInstructionPacket roundTrip(CameraInstructionPacket packet, BedrockCodec encoder, BedrockCodec decoder) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            encoder.tryEncode(helper(encoder), buffer, packet);
            int id = decoder.getPacketDefinition(CameraInstructionPacket.class).getId();
            return (CameraInstructionPacket) decoder.tryDecode(helper(decoder), buffer, id);
        } finally {
            buffer.release();
        }
    }

    private static BedrockCodecHelper helper(BedrockCodec codec) {
        BedrockCodecHelper helper = codec.createHelper();
        helper.setCameraPresetDefinitions(DefaultCameraPresets.getDefinitions());
        helper.setEncodingSettings(EncodingSettings.UNLIMITED);
        return helper;
    }
}
