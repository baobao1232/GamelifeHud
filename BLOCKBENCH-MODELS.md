# Blockbench model assets

Place native .bbmodel files in plugins/GamelifeHUD/models/, preserving subfolders. Example: plugins/GamelifeHUD/models/weapons/ak47.bbmodel

The importer retains cube geometry metadata, outliner bone hierarchy, texture dimensions, animation lengths, loop mode, keyframe times, channels, interpolation names, animator UUIDs and data points.

Commands:
- /glmodel list — list parsed models and animation counts.
- /glmodel info weapons/ak47 — inspect a model and its animation clips.
- /glmodel reload — rescan and parse the folder.

This is the importer/data stage only. It does not yet spawn a visible in-game model or play animations. Renderer and animation scheduler are follow-up stages. Existing item_model assets and CustomModelData are not changed.
