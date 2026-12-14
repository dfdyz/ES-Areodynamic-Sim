package com.dfdyz.esareosim.es.component;

import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.CameraView;
import com.lowdragmc.entitystudio.runtime.camera.CameraViewer;
import com.lowdragmc.entitystudio.runtime.entity.IESEntity;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodyComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponentRefType;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigNumber;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

public final class FlightCameraComponent extends CameraComponent {
    public static final String TYPE = "es_areo_sim:flight_camera";
    @Configurable(name = "es_areo_sim.flight.input") @ESComponentRefType(FlightInputComponent.class)
    public ESComponentRef input = new ESComponentRef();
    @Configurable(name = "es_areo_sim.flight.lag") @ConfigNumber(range = {0.05, 1.5})
    public float cameraLag = 0.32f;
    @Configurable(name = "es_areo_sim.flight.offset") @ConfigNumber(range = {-30, 30})
    public float pitchOffset;
    private transient float yaw, pitch;
    private transient int pilot = -1;
    private transient int epoch = -1;
    private transient FlightInputComponent controls;
    private transient RigidBodyComponent rigid;
    private transient FlightComponent flight;
    private final transient Vector3f offset = new Vector3f();
    private final transient Vector3f relative = new Vector3f();
    private final transient Vector3d position = new Vector3d();
    private final transient Quaternionf orientation = new Quaternionf();

    @Override
    public String type() { return TYPE; }

    @Override
    public CameraView view(CameraViewer viewer, CameraView dest) {
        if (!viewer.live || owner() == null || hostEntity() == null) return super.view(viewer, dest);
        var root = owner().root();
        if (epoch != root.structureEpoch()) {
            epoch = root.structureEpoch();
            rigid = root.getComponent(RigidBodyComponent.class);
            flight = root.getComponent(FlightComponent.class);
            controls = input.resolve(root) instanceof FlightInputComponent component ? component : null;
        }
        if (controls == null || !controls.isActive() || !controls.steeredHere()) return super.view(viewer, dest);
        controls.acquire();
        int driver = hostEntity().getControllingPassenger().getId();
        float weight = pilot != driver ? 1 : 1 - (float) Math.exp(-Math.max(0, viewer.lagSeconds) / Math.max(0.05f, cameraLag));
        pilot = driver;
        yaw = Mth.rotLerp(weight, yaw, controls.targetYaw());
        pitch = Mth.lerp(weight, pitch, Math.clamp(controls.targetPitch() + pitchOffset, -85f, 85f));
        float originalYaw = viewer.viewYaw;
        float originalPitch = viewer.viewPitch;
        double eyeX = viewer.eyeX, eyeY = viewer.eyeY, eyeZ = viewer.eyeZ;
        double feetX = viewer.feetX, feetY = viewer.feetY, feetZ = viewer.feetZ;
        try {
            anchorToAircraft(viewer);
            super.view(viewer.view(yaw, pitch), dest);
            boolean reverse = viewer.detached && viewer.reversed;
            CameraView.lensRotation(reverse ? yaw + 180 : yaw, reverse ? -pitch : pitch, 0, dest.rotation);
            return dest;
        } finally {
            viewer.view(originalYaw, originalPitch).eyes(eyeX, eyeY, eyeZ).feet(feetX, feetY, feetZ);
        }
    }

    private void anchorToAircraft(CameraViewer viewer) {
        var body = rigid == null || !rigid.isActive() ? null : rigid.currentBody();
        if (body == null || !body.isValid()) return;
        var arm = arm();
        var pivot = arm == null ? owner() : arm.owner();
        pivot.transform().worldPosition(offset);
        rigid.owner().transform().worldToLocal().transformPosition(offset, relative);
        body.renderRotation(viewer.partialTicks, orientation).transform(relative);
        body.renderPosition(viewer.partialTicks, position);
        if (flight != null) {
            var correction = flight.renderOffset();
            position.add(correction.x, correction.y, correction.z);
        }
        tree().toHostSpace(offset, offset);
        IESEntity.of(hostEntity()).esOrientation(viewer.partialTicks, orientation).transform(offset);
        position.add(relative.x - offset.x, relative.y - offset.y, relative.z - offset.z);
        viewer.feet(position.x, position.y, position.z);
        if (arm == null) viewer.eyes(position.x + offset.x, position.y + offset.y, position.z + offset.z);
        else viewer.eyes(position.x, position.y, position.z);
    }
}
