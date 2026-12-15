"""Build the FashionAIst game character with MPFB (MakeHuman for Blender, CC0 assets) and export a web-ready GLB.

Run headless:
  blender -b --python tools/avatar/build_avatar.py -- frontend/public/avatar/fashionaist-model.glb

Everything here is free and CC0: MPFB's base mesh, targets and the MakeHuman system assets. The character is
described in MakeHuman's own terms (phenotype sliders + assets), rigged with MPFB's Mixamo-compatible skeleton so
standard humanoid animations fit, shape keys are baked, textures are downsized for the browser, and it is exported
as one binary glTF.
"""

import importlib
import sys

import addon_utils
import bpy

OUT = sys.argv[sys.argv.index("--") + 1]

MPFB = next(m.__name__ for m in addon_utils.modules() if m.__name__.endswith(".mpfb"))
HumanService = importlib.import_module(MPFB + ".services.humanservice").HumanService

HUMAN = {
    "name": "fashionaist",
    "phenotype": {  # MakeHuman macro sliders, 0..1
        "gender": 0.0,       # female
        "age": 0.5,          # ~25 years
        "muscle": 0.45,
        "weight": 0.56,      # a soft, natural build
        "proportions": 0.55,
        "height": 0.5,       # ~158 cm; the app rescales to the customer's chosen height
        "cupsize": 0.5,
        "firmness": 0.5,
        "race": {"asian": 0.45, "caucasian": 0.33, "african": 0.22},
    },
    "rig": "mixamo",
    "eyes": "high-poly/high-poly.mhclo",
    "eyebrows": "eyebrow006/eyebrow006.mhclo",
    "eyelashes": "eyelashes02/eyelashes02.mhclo",
    "hair": "long01/long01.mhclo",
    "proxy": "",
    "teeth": "",
    "tongue": "",
    "clothes": [],
    "skin_mhmat": "young_asian_female/young_asian_female.mhmat",
    "skin_material_type": "MAKESKIN",   # plain textured materials export cleanly to glTF
    "eyes_material_type": "MAKESKIN",
    "targets": [],
}
SETTINGS = {
    # detailed helpers include the joint helper geometry the rig fitter uses to place bones; masked, so not exported
    "mask_helpers": True, "detailed_helpers": True, "extra_vertex_groups": True, "feet_on_ground": True,
    "scale": 0.1, "subdiv_levels": 0, "load_clothes": False, "material_instances": False,
}

# Order matters: the skeleton must be fitted to the FINAL body shape. MPFB fits rigs to the base shape, so build the
# body first, bake the phenotype into the mesh, then fit the Mixamo rig, then add hair/eyes/brows (which inherit
# weights from the rigged body).
PARTS = {k: HUMAN[k] for k in ("eyes", "eyebrows", "eyelashes", "hair")}
body_only = {**HUMAN, "rig": "", **{k: "" for k in PARTS}}

bpy.ops.wm.read_factory_settings(use_empty=True)
basemesh = HumanService.deserialize_from_dict(body_only, SETTINGS)

bpy.ops.object.select_all(action="DESELECT")
bpy.context.view_layer.objects.active = basemesh
basemesh.select_set(True)
if basemesh.data.shape_keys:
    bpy.ops.object.shape_key_remove(all=True, apply_mix=True)

HumanService.add_builtin_rig(basemesh, "mixamo", import_weights=True)
HumanService._check_add_bodyparts({**PARTS, "alternative_materials": {}}, basemesh, subdiv_levels=0)

# Modesty base layer: a fitted, skin-toned bodysuit cut from the body's own torso, so the character is never
# shown undressed (the designed garment is added on top in the browser).
import bmesh  # noqa: E402

body = next(o for o in bpy.data.objects if o.type == "MESH" and o.name.endswith(".body"))
suit = body.copy()
suit.data = body.data.copy()
suit.name = "fashionaist.basesuit"
bpy.context.scene.collection.objects.link(suit)
# Keep everything from the upper thigh to the shoulders, except arms, neck and head (by dominant bone).
excluded = {g.index for g in suit.vertex_groups
            if any(k in g.name for k in ("Arm", "Hand", "Neck", "Head"))}
zs = [v.co.z for v in suit.data.vertices]
floor_z, height = min(zs), max(zs) - min(zs)
bm = bmesh.new()
bm.from_mesh(suit.data)
deform = bm.verts.layers.deform.active
remove = []
for v in bm.verts:
    w = dict(v[deform]) if deform else {}
    dominant = max(w, key=w.get) if w else None
    in_band = floor_z + height * 0.40 < v.co.z < floor_z + height * 0.83
    if not in_band or dominant in excluded:
        remove.append(v)
bmesh.ops.delete(bm, geom=remove, context="VERTS")
bm.normal_update()
for v in bm.verts:
    v.co += v.normal * 0.0025
bm.to_mesh(suit.data)
bm.free()
mat = bpy.data.materials.new("fashionaist.basesuit")
mat.use_nodes = True
bsdf = mat.node_tree.nodes["Principled BSDF"]
bsdf.inputs["Base Color"].default_value = (0.62, 0.45, 0.36, 1)
bsdf.inputs["Roughness"].default_value = 0.55
suit.data.materials.clear()
suit.data.materials.append(mat)

# Web-friendly textures: at most 1024 px.
for img in bpy.data.images:
    if img.size[0] > 1024 or img.size[1] > 1024:
        w, h = img.size
        k = 1024 / max(w, h)
        img.scale(int(w * k), int(h * k))
        img.pack()

print("OBJECTS:", [(o.name, o.type) for o in bpy.data.objects])
bpy.ops.export_scene.gltf(
    filepath=OUT, export_format="GLB", export_apply=True, export_skins=True, export_morph=False,
    export_animations=False, export_yup=True, export_image_format="JPEG", export_jpeg_quality=85,
)
print("EXPORTED", OUT)
