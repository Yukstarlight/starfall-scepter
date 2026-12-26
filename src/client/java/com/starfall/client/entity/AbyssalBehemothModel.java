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

/** Model for 深渊巨兽 (Abyssal Behemoth): a four-legged deep-sea colossus with a heavy jaw,
 *  horns and a ridge of dorsal spines. Texture layout: 256 x 128. */
public class AbyssalBehemothModel extends EntityModel<LivingEntityRenderState> {
	private static final float DEG = (float) (Math.PI / 180.0);
	private final ModelPart body;
	private final ModelPart head;
	private final ModelPart jaw;
	private final ModelPart legFrontRight;
	private final ModelPart legFrontLeft;
	private final ModelPart legHindRight;
	private final ModelPart legHindLeft;
	private final ModelPart tail;
	private final ModelPart[] spines;

	public AbyssalBehemothModel(ModelPart root) {
		super(root);
		this.body = root.getChild("body");
		this.head = this.body.getChild("head");
		this.jaw = this.head.getChild("jaw");
		this.legFrontRight = root.getChild("leg_front_right");
		this.legFrontLeft = root.getChild("leg_front_left");
		this.legHindRight = root.getChild("leg_hind_right");
		this.legHindLeft = root.getChild("leg_hind_left");
		this.tail = this.body.getChild("tail");
		this.spines = new ModelPart[]{
				this.body.getChild("spine_0"),
				this.body.getChild("spine_1"),
				this.body.getChild("spine_2")
		};
	}

	public static LayerDefinition createBodyLayer() {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();

		PartDefinition body = root.addOrReplaceChild("body",
				CubeListBuilder.create().texOffs(0, 0).addBox(-12.0F, -10.0F, -20.0F, 24.0F, 20.0F, 40.0F),
				PartPose.offset(0.0F, 3.0F, 0.0F));

		PartDefinition head = body.addOrReplaceChild("head",
				CubeListBuilder.create()
						.texOffs(0, 64).addBox(-10.0F, -9.0F, -18.0F, 20.0F, 18.0F, 18.0F)
						.texOffs(196, 0).addBox(-13.0F, -16.0F, -12.0F, 3.0F, 11.0F, 3.0F)
						.texOffs(196, 0).addBox(10.0F, -16.0F, -12.0F, 3.0F, 11.0F, 3.0F),
				PartPose.offset(0.0F, -1.0F, -20.0F));
		head.addOrReplaceChild("jaw",
				CubeListBuilder.create().texOffs(80, 64).addBox(-8.0F, 0.0F, -14.0F, 16.0F, 6.0F, 14.0F),
				PartPose.offset(0.0F, 7.0F, -4.0F));

		// Four sturdy legs, feet resting on the model ground plane (y = 24). The pivot sits at the
		// body's underside (y = 11) so each leg swings from where it meets the torso instead of
		// sweeping like a pendulum anchored near the spine.
		CubeListBuilder leg = CubeListBuilder.create()
				.texOffs(144, 32).addBox(-5.0F, -13.0F, -5.0F, 10.0F, 26.0F, 10.0F)
				.texOffs(144, 40).addBox(-6.0F, 8.0F, -6.0F, 12.0F, 5.0F, 12.0F);
		root.addOrReplaceChild("leg_front_right", leg, PartPose.offset(-11.0F, 11.0F, -12.0F));
		root.addOrReplaceChild("leg_front_left", leg, PartPose.offset(11.0F, 11.0F, -12.0F));
		root.addOrReplaceChild("leg_hind_right", leg, PartPose.offset(-11.0F, 11.0F, 12.0F));
		root.addOrReplaceChild("leg_hind_left", leg, PartPose.offset(11.0F, 11.0F, 12.0F));

		// Dorsal ridge spines along the back.
		CubeListBuilder spine = CubeListBuilder.create().texOffs(210, 0).addBox(-2.0F, -9.0F, -7.0F, 4.0F, 10.0F, 12.0F);
		body.addOrReplaceChild("spine_0", spine, PartPose.offsetAndRotation(0.0F, -10.0F, -11.0F, -0.25F, 0.0F, 0.0F));
		body.addOrReplaceChild("spine_1", spine, PartPose.offsetAndRotation(0.0F, -10.0F, 0.0F, 0.0F, 0.0F, 0.0F));
		body.addOrReplaceChild("spine_2", spine, PartPose.offsetAndRotation(0.0F, -10.0F, 11.0F, 0.22F, 0.0F, 0.0F));

		body.addOrReplaceChild("tail",
				CubeListBuilder.create().texOffs(144, 60).addBox(-5.0F, -4.0F, 0.0F, 10.0F, 8.0F, 26.0F),
				PartPose.offsetAndRotation(0.0F, 1.0F, 20.0F, 0.08F, 0.0F, 0.0F));

		return LayerDefinition.create(mesh, 256, 128);
	}

	@Override
	public void setupAnim(LivingEntityRenderState state) {
		super.setupAnim(state);
		float limb = state.walkAnimationPos;
		float amp = Math.min(1.0F, state.walkAnimationSpeed);
		float age = state.ageInTicks;

		// Heavy breathing body and spine sway.
		this.body.y = 3.0F + Mth.cos(age * 0.06F) * 0.6F;
		for (int i = 0; i < this.spines.length; i++) {
			this.spines[i].xRot = (i - 1) * 0.2F + Mth.sin(age * 0.09F + i * 0.7F) * 0.08F;
		}

		// Head tracks the look direction; jaw idles half open and chomps while walking.
		this.head.xRot = 0.06F + state.xRot * DEG * 0.75F;
		this.head.yRot = state.yRot * DEG * 0.75F;
		this.jaw.xRot = 0.12F + (0.5F + 0.5F * Mth.sin(age * 0.11F)) * 0.16F + amp * 0.12F * (0.5F + 0.5F * Mth.sin(limb * 1.4F));

		// Quadruped gait.
		float swing = 0.55F * amp;
		this.legFrontRight.xRot = Mth.cos(limb * 0.6662F) * swing;
		this.legFrontLeft.xRot = Mth.cos(limb * 0.6662F + (float) Math.PI) * swing;
		this.legHindRight.xRot = Mth.cos(limb * 0.6662F + (float) Math.PI) * swing;
		this.legHindLeft.xRot = Mth.cos(limb * 0.6662F) * swing;

		// Tail sweeps lazily behind.
		this.tail.yRot = Mth.sin(age * 0.07F + limb * 0.35F) * 0.35F;
		this.tail.xRot = 0.08F + Mth.sin(limb * 0.6662F) * 0.12F * amp;
	}
}
