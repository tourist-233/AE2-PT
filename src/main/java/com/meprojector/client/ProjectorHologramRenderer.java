package com.meprojector.client;

import com.meprojector.MeProjectorMod;
import com.meprojector.block.MeProjectorBlock;
import com.meprojector.blockentity.MeProjectorBlockEntity;
import com.meprojector.init.ModBlocks;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import appeng.api.util.AEColor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;

/** 机头 blockstate 组合 AE2 已联网合成终端的三层原生模型，渲染器只负责定位、着色和光束。 */
public final class ProjectorHologramRenderer implements BlockEntityRenderer<MeProjectorBlockEntity> {
    private static final ResourceLocation BEAM = ResourceLocation.fromNamespaceAndPath(
            MeProjectorMod.MOD_ID, "textures/block/projection_beam.png");
    private final RandomSource random = RandomSource.create(0x5EEDL);

    public ProjectorHologramRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public AABB getRenderBoundingBox(MeProjectorBlockEntity projector) {
        var facing = projector.getBlockState().getValue(MeProjectorBlock.FACING);
        return new AABB(projector.getBlockPos()).expandTowards(facing.getStepX(), facing.getStepY(), facing.getStepZ()).inflate(0.15);
    }

    @Override
    public void render(MeProjectorBlockEntity projector, float partialTick, PoseStack pose,
            MultiBufferSource buffers, int packedLight, int packedOverlay) {
        var level = projector.getLevel();
        var state = projector.getBlockState();
        if (level == null || !state.getValue(MeProjectorBlock.ACTIVE)) return;
        var facing = state.getValue(MeProjectorBlock.FACING);
        float time = (level.getGameTime() & 0x7FFFFF) + partialTick;
        float offset = 0.76f + 0.025f * Mth.sin(time * 0.085f);
        var cableColor = state.getValue(MeProjectorBlock.CABLE_COLOR);
        boolean coloredByCable = cableColor != AEColor.TRANSPARENT;
        int beamRgb = coloredByCable ? cableColor.getVariantByTintIndex(AEColor.TINTINDEX_BRIGHT) : 0xAEDCFF;
        float beamR = (beamRgb >> 16 & 255) / 255f;
        float beamG = (beamRgb >> 8 & 255) / 255f;
        float beamB = (beamRgb & 255) / 255f;
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        var eye = camera.getPosition();
        var pos = projector.getBlockPos();
        double dx = eye.x - (pos.getX() + 0.5 + facing.getStepX() * offset);
        double dy = eye.y - (pos.getY() + 0.5 + facing.getStepY() * offset);
        double dz = eye.z - (pos.getZ() + 0.5 + facing.getStepZ() * offset);
        double horizontal = Math.hypot(dx, dz);
        // 模型正面是 -Z。正上/下方没有水平投影，改用镜头航向避免微小误差引发翻转。
        float yaw = horizontal > 1e-5 ? (float) Math.atan2(-dx, -dz) : -camera.getYRot() * Mth.DEG_TO_RAD;
        float pitch = (float) Math.atan2(dy, horizontal);
        float alpha = 0.85f + 0.045f * Mth.sin(time * 0.16f);
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.pushPose();
        pose.mulPose(facing.getRotation());
        // 沿发射轴求与旋转后面板包围盒的交点，侧看墙挂投影时光束不会穿过屏幕。
        float lateral = facing.getStepX() * Mth.cos(yaw) - facing.getStepZ() * Mth.sin(yaw);
        float depth = facing.getStepX() * Mth.sin(yaw) + facing.getStepZ() * Mth.cos(yaw);
        float height = facing.getStepY() * Mth.cos(pitch) + depth * Mth.sin(pitch);
        float normal = depth * Mth.cos(pitch) - facing.getStepY() * Mth.sin(pitch);
        float end = offset - 0.435f / Math.max(Math.max(Math.abs(lateral), Math.abs(height)), 4 * Math.abs(normal));
        var beam = buffers.getBuffer(RenderType.entityTranslucentEmissive(BEAM, false));
        for (int i = 0; i < 2; i++) {
            ray(beam, pose.last(), -0.085f, 1f / 16, 0, 1, beamR, beamG, beamB);
            ray(beam, pose.last(), 0.085f, 1f / 16, 1, 1, beamR, beamG, beamB);
            ray(beam, pose.last(), 0.27f, end, 1, 0, beamR, beamG, beamB);
            ray(beam, pose.last(), -0.27f, end, 0, 0, beamR, beamG, beamB);
            pose.mulPose(Axis.YP.rotationDegrees(90));
        }
        pose.popPose();

        // 安装面只决定投影中心；每个客户端独立朝向自己的相机。
        pose.translate(facing.getStepX() * offset, facing.getStepY() * offset, facing.getStepZ() * offset);
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(pitch));
        pose.scale(1.16f, 1.16f, 1.16f);
        pose.translate(-0.5, -0.5, -1.5 / 16);
        var head = ModBlocks.ME_PROJECTOR_HEAD.get().defaultBlockState();
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(head);
        var consumer = buffers.getBuffer(RenderType.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS));
        for (var quad : model.getQuads(head, null, random, ModelData.EMPTY, null)) {
            int rgb;
            if (quad.isTinted()) {
                rgb = (coloredByCable ? cableColor : AEColor.TRANSPARENT).getVariantByTintIndex(quad.getTintIndex());
            } else {
                rgb = coloredByCable ? cableColor.getVariantByTintIndex(AEColor.TINTINDEX_BRIGHT) : 0xffffff;
            }
            consumer.putBulkData(pose.last(), quad, (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f,
                    (rgb & 255) / 255f, alpha, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        }
        pose.popPose();
    }

    private static void ray(VertexConsumer out, PoseStack.Pose pose, float x, float y, float u, float v,
            float red, float green, float blue) {
        out.addVertex(pose, x, y, 0).setColor(red, green, blue, 220).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 0, 1);
    }
}
