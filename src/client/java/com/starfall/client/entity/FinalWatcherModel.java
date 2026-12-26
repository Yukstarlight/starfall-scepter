package com.starfall.client.entity;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;

/** Model for 终焉守望者 (Final Watcher): a floating robed sentinel with a single radiant eye,
 *  a crown of floating shards and drifting hem tendrils. Texture layout: 256 x 128. */
public class FinalWatcherModel extends EntityModel<LivingEntityRenderState> {
	private static final float DEG = (float) (Math.PI / 180.0);
	private final ModelPart rootPart;
	private final ModelPart robe;
	private final ModelPart hood;
	private final ModelPart eye;
	private final ModelPart armLeft;
	private final ModelPart armRight;
	private final ModelPart[] crown;
	private final ModelPart[] tendrils;

	public FinalWatcherModel(ModelPart root) {
		super(root);
		this.rootPart = root;
		this.robe = root.getChild("robe");
		this.hood = this.robe.getChild("hood");
		this.eye = this.hood.getChild("eye");
		this.armLeft = this.robe.getChild("arm_left");
		this.armRight = this.robe.getChild("arm_right");
		this.crown = new ModelPart[]{
				this.hood.getChild("crown_0"), this.hood.getChild("crown_1"), this.hood.getChild("crown_2"),
				this.hood.getChild("crown_3"), this.hood.getChild("crown_4")
		};
		this.tendrils = new ModelPart[]{
				this.robe.getChild("tendril_0"), this.robe.getChild("tendril_1"),
				this.robe.getChild("tendril_2"), this.robe.getChild("tendril_3")
		};
	}

	public static LayerDefinition createBodyLayer() {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();

		PartDefinition robe = root.addOrReplaceChild("robe",
				CubeListBuilder.create().texOffs(0, 0).addBox(-8.0F, 0.0F, -7.0F, 16.0F, 30.0F, 14.0F),
				PartPose.offset(0.0F, -6.0F, 0.0F));

		robe.addOrReplaceChild("arm_left",
				CubeListBuilder.create().texOffs(64, 40).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 20.0F, 4.0F),
				PartPose.offsetAndRotation(10.0F, 3.0F, 0.0F, 0.0F, 0.0F, -0.22F));
		robe.addOrReplaceChild("arm_right",
				CubeListBuilder.create().texOffs(64, 40).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 20.0F, 4.0F),
				PartPose.offsetAndRotation(-10.0F, 3.0F, 0.0F, 0.0F, 0.0F, 0.22F));

		CubeListBuilder tendril = CubeListBuilder.create().texOffs(96, 40).addBox(-1.5F, 0.0F, -1.5F, 3.0F, 12.0F, 3.0F);
		robe.addOrReplaceChild("tendril_0", tendril, PartPose.offset(-5.5F, 23.0F, -4.0F));
		robe.addOrReplaceChild("tendril_1", tendril, PartPose.offset(5.5F, 23.0F, -4.0F));
		robe.addOrReplaceChild("tendril_2", tendril, PartPose.offset(-5.5F, 23.0F, 4.0F));
		robe.addOrReplaceChild("tendril_3", tendril, PartPose.offset(5.5F, 23.0F, 4.0F));

		PartDefinition hood = robe.addOrReplaceChild("hood",
				CubeListBuilder.create().texOffs(64, 0).addBox(-7.0F, -14.0F, -7.0F, 14.0F, 14.0F, 14.0F),
				PartPose.offset(0.0F, -1.0F, -1.0F));
		hood.addOrReplaceChild("eye",
				CubeListBuilder.create().texOffs(0, 64).addBox(-5.0F, -3.0F, -2.0F, 10.0F, 6.0F, 3.0F),
				PartPose.offset(0.0F, 2.0F, -7.2F));

		CubeListBuilder spike = CubeListBuilder.create().texOffs(48, 64).addBox(-1.0F, -11.0F, -1.0F, 2.0F, 11.0F, 2.0F);
		float[] xs = {-9.0F, -4.5F, 0.0F, 4.5F, 9.0F};
		float[] tilts = {-0.55F, -0.25F, 0.0F, 0.25F, 0.55F};
		for (int i = 0; i < 5; i++) {
			hood.addOrReplaceChild("crown_" + i, spike,
					PartPose.offsetAndRotation(xs[i], -13.0F, -1.0F, 0.0F, 0.0F, tilts[i]));
		}
		return LayerDefinition.create(mesh, 256, 128);
	}

	@Override
	public void setupAnim(LivingEntityRenderState state) {
		super.setupAnim(state);
		float limb = state.walkAnimationPos;
		float amp = Math.min(1.0F, state.walkAnimationSpeed);
		float age = state.ageInTicks;

		// The watcher hovers just above the ground.
		this.rootPart.y = -4.0F + Mth.sin(age * 0.07F) * 1.1F;

		this.hood.xRot = state.xRot * DEG * 0.6F + Mth.sin(age * 0.05F) * 0.03F;
		this.hood.yRot = state.yRot * DEG * 0.6F;
		this.eye.z = -7.2F - 0.25F * (0.5F + 0.5F * Mth.sin(age * 0.18F));

		for (int i = 0; i < this.crown.length; i++) {
			float tilt = (i - 2) * 0.27F;
			this.crown[i].zRot = tilt + Mth.sin(age * 0.08F + i * 0.9F) * 0.07F;
		}

		// Robe arms and hem tendrils drift with movement and idle sway.
		this.armLeft.zRot = -0.22F + Mth.cos(limb * 0.6662F) * 0.32F * amp + Mth.sin(age * 0.06F) * 0.06F;
		this.armRight.zRot = 0.22F - Mth.cos(limb * 0.6662F) * 0.32F * amp - Mth.sin(age * 0.06F + 0.6F) * 0.06F;
		for (int i = 0; i < this.tendrils.length; i++) {
			this.tendrils[i].xRot = Mth.sin(age * 0.09F + i * 1.3F) * 0.22F
					+ Mth.cos(limb * 0.6662F + i) * 0.18F * amp;
			this.tendrils[i].zRot = Mth.sin(age * 0.07F + i * 0.8F) * 0.12F;
		}
	}
}
