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
    private static final float SCALE = 1.16f;
    private static final float HALF_WIDTH = 6f / 16 * SCALE;
    private static final float HALF_DEPTH = 1.5f / 16 * SCALE;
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
        int beamRgb = cableColor == AEColor.TRANSPARENT ? 0xAEDCFF : cableColor.whiteVariant;
        float alpha = 0.85f + 0.045f * Mth.sin(time * 0.16f);
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.pushPose();
        pose.mulPose(facing.getRotation());
        // 面板水平时，竖向投射接到底面，横向投射接到窄边。
        boolean vertical = facing.getAxis().isVertical();
        float end = offset - (vertical ? HALF_DEPTH : HALF_WIDTH);
        var beam = buffers.getBuffer(RenderType.entityTranslucentEmissive(BEAM, false));
        // 四面扩散光幕包住两道交叉的亮芯，从斜侧看也有连续的光。
        for (int i = 0; i < 4; i++) {
            float width = vertical || i % 2 == 0 ? 0.37f : 0.1f;
            float depth = vertical || i % 2 != 0 ? 0.37f : 0.1f;
            sheet(beam, pose.last(), end, width, depth, 0x98000000 | beamRgb);
            if (i < 2) sheet(beam, pose.last(), end, width * 0.75f, 0, 0xff000000 | beamRgb);
            pose.mulPose(Axis.YP.rotationDegrees(90));
        }
        pose.popPose();

        // AE2 面板正面为 -Z，绕 X 轴正转 90° 后固定指向世界 +Y。
        pose.translate(facing.getStepX() * offset, facing.getStepY() * offset, facing.getStepZ() * offset);
        pose.mulPose(Axis.XP.rotationDegrees(90));
        pose.scale(SCALE, SCALE, SCALE);
        pose.translate(-0.5, -0.5, -1.5 / 16);
        var head = ModBlocks.ME_PROJECTOR_HEAD.get().defaultBlockState();
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(head);
        var consumer = buffers.getBuffer(RenderType.entityTranslucentCull(TextureAtlas.LOCATION_BLOCKS));
        for (var quad : model.getQuads(head, null, random, ModelData.EMPTY, null)) {
            int rgb = quad.isTinted() ? cableColor.getVariantByTintIndex(quad.getTintIndex()) : 0xffffff;
            consumer.putBulkData(pose.last(), quad, (rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f,
                    (rgb & 255) / 255f, alpha, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        }
        pose.popPose();
    }

    private static void sheet(VertexConsumer out, PoseStack.Pose pose, float end, float width, float depth, int argb) {
        float startZ = depth == 0 ? 0 : 0.085f;
        ray(out, pose, -0.085f, 1f / 16, startZ, 0, 1, argb);
        ray(out, pose, 0.085f, 1f / 16, startZ, 1, 1, argb);
        ray(out, pose, width, end, depth, 1, 0, argb);
        ray(out, pose, -width, end, depth, 0, 0, argb);
    }

    private static void ray(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float u, float v, int argb) {
        out.addVertex(pose, x, y, z).setColor(argb).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 0, 1);
    }
}
