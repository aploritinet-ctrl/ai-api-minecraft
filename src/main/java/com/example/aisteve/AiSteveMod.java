package com.example.aisteve;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public class AiSteveMod implements ModInitializer {
    public static final String ID = "aisteve";
    public static final EntityType<AiSteveEntity> AI_STEVE = register();

    private static EntityType<AiSteveEntity> register() {
        Identifier id = Identifier.fromNamespaceAndPath(ID, "ai_steve");
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, id,
                EntityType.Builder.of(AiSteveEntity::new, MobCategory.MISC)
                        .sized(0.6f, 1.8f)
                        .build(ResourceKey.create(Registries.ENTITY_TYPE, id)));
    }

    @Override
    public void onInitialize() {
        FabricDefaultAttributeRegistry.register(AI_STEVE, AiSteveEntity.createAttributes());
    }
}
