package com.mairwunnx.worldapi.mixin;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBox;
import net.minecraft.commands.ParseContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The tree a command box parses with, protected in the game: since 26.4 the server keeps its commands only there. */
@Mixin(CommandBox.class)
public interface CommandBoxAccess {
    @Accessor("dispatcher")
    CommandDispatcher<ParseContext> worldapi$dispatcher();
}
