package net.j40climb.mallet.client.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import net.j40climb.mallet.client.SwatchSample;
import net.j40climb.mallet.client.SwatchSprite;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(SpriteContents.class)
abstract class SpriteContentsMixin implements SwatchSprite {
    @Shadow @Final private NativeImage originalImage;
    @Unique private SwatchSample workshop$sample;

    @Override public NativeImage workshop$originalImage() { return originalImage; }
    @Override public SwatchSample workshop$metadata() { return workshop$sample; }

    @Override public SwatchSample workshop$measure() {
        var sprite = (SpriteContents) (Object) this;
        workshop$sample = SwatchSample.measure(originalImage.getWidth(), originalImage.getHeight(),
                sprite.width(), sprite.height(), this::workshop$pixel);
        return workshop$sample;
    }
}
