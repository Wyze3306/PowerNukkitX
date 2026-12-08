package org.cloudburstmc.protocol.bedrock.data.camera;

import org.cloudburstmc.math.vector.Vector2f;
import org.cloudburstmc.math.vector.Vector3f;
import org.cloudburstmc.protocol.bedrock.data.camera.instruction.EntityOffsetOption;
import org.cloudburstmc.protocol.bedrock.data.camera.instruction.FacingOption;
import org.cloudburstmc.protocol.bedrock.data.camera.instruction.PosOption;
import org.cloudburstmc.protocol.bedrock.data.camera.instruction.RotOption;
import org.cloudburstmc.protocol.bedrock.data.camera.instruction.ViewOffsetOption;
import org.cloudburstmc.protocol.common.NamedDefinition;
import org.cloudburstmc.protocol.common.util.OptionalBoolean;

/**
 * Camera "set" instruction as it was before bedrock-protocol 1.26.70, with the same members, kept so that
 * plugins built against it still load and run. {@link #toInstruction()} gives the current form.
 */
@Deprecated
public class CameraSetInstruction {
    private NamedDefinition preset;
    private EaseOption ease;
    private Vector3f pos;
    private Vector2f rot;
    private Vector3f facing;
    private Vector2f viewOffset;
    private Vector3f entityOffset;
    private OptionalBoolean defaultPreset = OptionalBoolean.empty();
    private boolean removeIgnoreStartingValuesComponent;

    public CameraSetInstruction() {
    }

    public CameraSetInstruction(NamedDefinition preset, EaseOption ease, Vector3f pos, Vector2f rot, Vector3f facing,
                                Vector2f viewOffset, Vector3f entityOffset, OptionalBoolean defaultPreset,
                                boolean removeIgnoreStartingValuesComponent) {
        this.preset = preset;
        this.ease = ease;
        this.pos = pos;
        this.rot = rot;
        this.facing = facing;
        this.viewOffset = viewOffset;
        this.entityOffset = entityOffset;
        this.defaultPreset = defaultPreset == null ? OptionalBoolean.empty() : defaultPreset;
        this.removeIgnoreStartingValuesComponent = removeIgnoreStartingValuesComponent;
    }

    public static CameraSetInstructionBuilder builder() {
        return new CameraSetInstructionBuilder();
    }

    public org.cloudburstmc.protocol.bedrock.data.camera.instruction.CameraSetInstruction toInstruction() {
        var set = new org.cloudburstmc.protocol.bedrock.data.camera.instruction.CameraSetInstruction();
        set.setPreset(preset);
        if (ease != null) {
            var option = new org.cloudburstmc.protocol.bedrock.data.camera.instruction.EaseOption();
            option.setType(ease.getType() == null ? EasingFunction.LINEAR : ease.getType().toFunction());
            option.setTime(ease.getTime());
            set.setEase(option);
        }
        if (pos != null) {
            PosOption option = new PosOption();
            option.setPos(pos);
            set.setPos(option);
        }
        if (rot != null) {
            RotOption option = new RotOption();
            option.setX(rot.getX());
            option.setY(rot.getY());
            set.setRot(option);
        }
        if (facing != null) {
            FacingOption option = new FacingOption();
            option.setPos(facing);
            set.setFacing(option);
        }
        if (viewOffset != null) {
            ViewOffsetOption option = new ViewOffsetOption();
            option.setX(viewOffset.getX());
            option.setY(viewOffset.getY());
            set.setViewOffset(option);
        }
        if (entityOffset != null) {
            EntityOffsetOption option = new EntityOffsetOption();
            option.setEntityOffsetX(entityOffset.getX());
            option.setEntityOffsetY(entityOffset.getY());
            option.setEntityOffsetZ(entityOffset.getZ());
            set.setEntityOffset(option);
        }
        set.setDefaultValue(defaultPreset == null ? OptionalBoolean.empty() : defaultPreset);
        set.setRemoveIgnoreStartingValuesComponent(removeIgnoreStartingValuesComponent);
        return set;
    }

    public NamedDefinition getPreset() {
        return preset;
    }

    public EaseOption getEase() {
        return ease;
    }

    public Vector3f getPos() {
        return pos;
    }

    public Vector2f getRot() {
        return rot;
    }

    public Vector3f getFacing() {
        return facing;
    }

    public Vector2f getViewOffset() {
        return viewOffset;
    }

    public Vector3f getEntityOffset() {
        return entityOffset;
    }

    public OptionalBoolean getDefaultPreset() {
        return defaultPreset;
    }

    public boolean isRemoveIgnoreStartingValuesComponent() {
        return removeIgnoreStartingValuesComponent;
    }

    public void setPreset(NamedDefinition preset) {
        this.preset = preset;
    }

    public void setEase(EaseOption ease) {
        this.ease = ease;
    }

    public void setPos(Vector3f pos) {
        this.pos = pos;
    }

    public void setRot(Vector2f rot) {
        this.rot = rot;
    }

    public void setFacing(Vector3f facing) {
        this.facing = facing;
    }

    public void setViewOffset(Vector2f viewOffset) {
        this.viewOffset = viewOffset;
    }

    public void setEntityOffset(Vector3f entityOffset) {
        this.entityOffset = entityOffset;
    }

    public void setDefaultPreset(OptionalBoolean defaultPreset) {
        this.defaultPreset = defaultPreset;
    }

    public void setRemoveIgnoreStartingValuesComponent(boolean removeIgnoreStartingValuesComponent) {
        this.removeIgnoreStartingValuesComponent = removeIgnoreStartingValuesComponent;
    }

    @Deprecated
    public static class EaseOption {
        private final EasingType type;
        private final float time;

        public EaseOption(EasingType type, float time) {
            this.type = type;
            this.time = time;
        }

        public EasingType getType() {
            return type;
        }

        public float getTime() {
            return time;
        }
    }

    @Deprecated
    public static class CameraSetInstructionBuilder {
        private NamedDefinition preset;
        private EaseOption ease;
        private Vector3f pos;
        private Vector2f rot;
        private Vector3f facing;
        private Vector2f viewOffset;
        private Vector3f entityOffset;
        private OptionalBoolean defaultPreset = OptionalBoolean.empty();
        private boolean removeIgnoreStartingValuesComponent;

        CameraSetInstructionBuilder() {
        }

        public CameraSetInstructionBuilder preset(NamedDefinition preset) {
            this.preset = preset;
            return this;
        }

        public CameraSetInstructionBuilder ease(EaseOption ease) {
            this.ease = ease;
            return this;
        }

        public CameraSetInstructionBuilder pos(Vector3f pos) {
            this.pos = pos;
            return this;
        }

        public CameraSetInstructionBuilder rot(Vector2f rot) {
            this.rot = rot;
            return this;
        }

        public CameraSetInstructionBuilder facing(Vector3f facing) {
            this.facing = facing;
            return this;
        }

        public CameraSetInstructionBuilder viewOffset(Vector2f viewOffset) {
            this.viewOffset = viewOffset;
            return this;
        }

        public CameraSetInstructionBuilder entityOffset(Vector3f entityOffset) {
            this.entityOffset = entityOffset;
            return this;
        }

        public CameraSetInstructionBuilder defaultPreset(OptionalBoolean defaultPreset) {
            this.defaultPreset = defaultPreset;
            return this;
        }

        public CameraSetInstructionBuilder removeIgnoreStartingValuesComponent(boolean removeIgnoreStartingValuesComponent) {
            this.removeIgnoreStartingValuesComponent = removeIgnoreStartingValuesComponent;
            return this;
        }

        public CameraSetInstruction build() {
            return new CameraSetInstruction(preset, ease, pos, rot, facing, viewOffset, entityOffset, defaultPreset,
                    removeIgnoreStartingValuesComponent);
        }
    }
}
