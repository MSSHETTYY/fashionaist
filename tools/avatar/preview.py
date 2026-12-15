"""Render a quick front + three-quarter preview of the exported GLB (Cycles on CPU, low samples).

  blender -b --python tools/avatar/preview.py -- <model.glb> <out.png>
"""
import math
import sys

import bpy

args = sys.argv[sys.argv.index("--") + 1:]
GLB, OUT = args[0], args[1]

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=GLB)

scene = bpy.context.scene
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = 24
scene.cycles.use_denoising = True
scene.render.resolution_x = 520
scene.render.resolution_y = 860
scene.render.film_transparent = False
world = bpy.data.worlds.new("w")
world.use_nodes = True
world.node_tree.nodes["Background"].inputs[0].default_value = (0.93, 0.9, 0.86, 1)
world.node_tree.nodes["Background"].inputs[1].default_value = 0.6
scene.world = world

for name, loc, energy in (("key", (2.5, -3, 3.5), 900), ("fill", (-3, -2, 2), 350), ("rim", (0, 3, 3), 500)):
    light = bpy.data.lights.new(name, "AREA")
    light.energy = energy
    light.size = 2.5
    obj = bpy.data.objects.new(name, light)
    obj.location = loc
    obj.rotation_euler = (math.radians(55), 0, math.atan2(loc[0], -loc[1]))
    scene.collection.objects.link(obj)

cam = bpy.data.objects.new("cam", bpy.data.cameras.new("cam"))
cam.data.lens = 60
scene.collection.objects.link(cam)
scene.camera = cam

for i, angle in enumerate((0, 35)):
    a = math.radians(angle)
    cam.location = (4.2 * math.sin(a), -4.2 * math.cos(a), 1.0)
    cam.rotation_euler = (math.radians(89), 0, a)
    scene.render.filepath = OUT.replace(".png", f"-{i}.png")
    bpy.ops.render.render(write_still=True)
print("RENDERED")
