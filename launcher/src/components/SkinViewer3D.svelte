<script lang="ts">
  // 3D-персонаж на skinview3d. Рендер ведёт общий тикер (собственный цикл просмотрщика выключен).
  // three.js и skinview3d грузятся лениво отдельным чанком: интерфейс открывается, не дожидаясь 3D.
  import { onMount } from "svelte";
  import type { SkinViewer } from "skinview3d";
  import { addTick, motion } from "../lib/ticker";

  type Engine = [typeof import("skinview3d"), typeof import("three")];
  let engine: Promise<Engine> | null = null;
  const loadEngine = () => (engine ??= Promise.all([import("skinview3d"), import("three")]));

  /** Отступ UV внутрь каждой грани, в текселях: грань не берёт пиксели соседнего участка атласа. */
  const UV_INSET = 0.02;

  type Three = Engine[1];
  type MeshLike = { isMesh?: boolean; geometry: import("three").BufferGeometry; material: unknown };

  /** Сдвигает UV каждой грани коробки (по 4 вершины) внутрь её прямоугольника в атласе. */
  function insetUVs(geometry: import("three").BufferGeometry, texW: number, texH: number) {
    const uv = geometry.getAttribute("uv");
    if (!uv) return;
    const du = UV_INSET / texW;
    const dv = UV_INSET / texH;
    for (let f = 0; f + 3 < uv.count; f += 4) {
      let u0 = Infinity, u1 = -Infinity, v0 = Infinity, v1 = -Infinity;
      for (let i = f; i < f + 4; i++) {
        u0 = Math.min(u0, uv.getX(i));
        u1 = Math.max(u1, uv.getX(i));
        v0 = Math.min(v0, uv.getY(i));
        v1 = Math.max(v1, uv.getY(i));
      }
      for (let i = f; i < f + 4; i++) {
        const x = uv.getX(i);
        const y = uv.getY(i);
        uv.setXY(i, u1 > u0 ? (x === u0 ? x + du : x - du) : x, v1 > v0 ? (y === v0 ? y + dv : y - dv) : y);
      }
    }
    uv.needsUpdate = true;
  }

  /** Чёткие пиксели без mipmaps и вырезание пустых пикселей второго слоя без полупрозрачного контура. */
  function tuneModel(root: import("three").Object3D, three: Three, texW: number, texH: number) {
    root.traverse((obj) => {
      const mesh = obj as unknown as MeshLike;
      if (!mesh.isMesh) return;
      // skinview3d переписывает UV рук при каждой смене модели (loadSkin): если UV не совпадают
      // с тем, что мы записали в прошлый раз, это свежие UV библиотеки — сдвигаем их заново.
      const uv = mesh.geometry.getAttribute("uv");
      // Отметка на геометрии, а не на меше: у ушей левая и правая часть делят одну геометрию.
      const done = mesh.geometry.userData.phaseInset as Float32Array | undefined;
      const current = uv?.array as Float32Array | undefined;
      if (current && !(done && done.length === current.length && done.every((x, i) => x === current[i]))) {
        insetUVs(mesh.geometry, texW, texH);
        mesh.geometry.userData.phaseInset = Float32Array.from(current);
      }
      const mats = (Array.isArray(mesh.material) ? mesh.material : [mesh.material]) as import("three").MeshStandardMaterial[];
      for (const m of mats) {
        const tex = m.map;
        if (tex && tex.generateMipmaps) {
          tex.generateMipmaps = false;
          tex.minFilter = three.NearestFilter;
          tex.magFilter = three.NearestFilter;
          tex.anisotropy = 1;
          tex.needsUpdate = true;
        }
        // Второй слой и плащ: пиксель либо есть, либо нет. Полупрозрачность и сортировка не нужны.
        if (m.transparent || m.alphaTest > 0) {
          m.transparent = false;
          m.alphaTest = 0.5;
          m.depthWrite = true;
          m.needsUpdate = true;
        }
      }
    });
  }

  let {
    skin,
    cape = null,
    slim = false,
    stance = "idle",
    interactive = true,
    zoom = 0.86,
    yaw = 0.5,
    active = true,
    onrotate,
  }: {
    skin: string | null;
    cape?: string | null;
    slim?: boolean;
    stance?: "idle" | "walk";
    interactive?: boolean;
    zoom?: number;
    yaw?: number;
    /** false — раздел скрыт: кадры не рисуются, тикер не держит подписку. */
    active?: boolean;
    onrotate?: () => void;
  } = $props();

  let host: HTMLDivElement;
  let canvas: HTMLCanvasElement;
  let viewer = $state.raw<SkinViewer | null>(null);
  let frame = $state.raw<((dt: number) => void) | null>(null);

  // Кадры идут, только пока модель на экране.
  $effect(() => {
    const f = frame;
    if (!f || !active) return;
    return addTick(f);
  });
  let sv = $state.raw<typeof import("skinview3d") | null>(null);
  let tuneSkin = () => {};
  let tuneCape = () => {};
  let targetYaw = 0;

  $effect(() => {
    targetYaw = yaw;
  });
  let shown = $state(false);

  // Ниже этого соотношения сторон персонаж с плащом перестаёт помещаться по ширине — отдаляем камеру.
  const MIN_ASPECT = 0.62;
  // Меньше — окно свёрнуто или скрыто: размер не трогаем, чтобы после разворота не было скачка.
  const MIN_SIDE = 48;

  export function resetView() {
    if (!viewer) return;
    const z = viewer.zoom;
    viewer.controls.reset();
    viewer.zoom = z;
    targetYaw = yaw;
  }

  onMount(() => {
    let disposed = false;
    let cleanup: (() => void) | undefined;
    loadEngine()
      .then(([skinview, three]) => {
        if (!disposed) cleanup = start(skinview, three);
      })
      .catch(() => {});
    return () => {
      disposed = true;
      cleanup?.();
    };
  });

  function start(skinview: Engine[0], three: Engine[1]) {
    const { DirectionalLight, LinearSRGBColorSpace } = three;
    // Прозрачный контекст создаём до three.js — он переиспользует его, и фон сцены остаётся видимым.
    const attrs = { alpha: true, premultipliedAlpha: true, antialias: true, preserveDrawingBuffer: false };
    canvas.getContext("webgl2", attrs) ?? canvas.getContext("webgl", attrs);
    const rect = host.getBoundingClientRect();
    const v = new skinview.SkinViewer({
      canvas,
      width: Math.max(1, Math.round(rect.width)),
      height: Math.max(1, Math.round(rect.height)),
      renderPaused: true,
      enableControls: interactive,
      fov: 30,
      zoom,
      pixelRatio: Math.min(window.devicePixelRatio || 1, 2),
    });
    v.background = null;
    v.globalLight.intensity = 2.1;
    v.cameraLight.intensity = 0.5;
    // Тёплая кромка света справа-сзади («Солнце») и мягкий лунный свет сверху.
    const rim = new DirectionalLight(0xf2c88a, 1.5);
    rim.position.set(32, 22, -44);
    v.scene.add(rim);
    const moonLight = new DirectionalLight(0xf4efe6, 0.7);
    moonLight.position.set(-36, 44, -20);
    v.scene.add(moonLight);
    v.controls.enableZoom = false;
    v.controls.enablePan = false;
    v.controls.rotateSpeed = 0.65;
    v.controls.enableDamping = true;
    v.controls.dampingFactor = 0.08;
    v.controls.minPolarAngle = Math.PI / 2 - 0.32;
    v.controls.maxPolarAngle = Math.PI / 2 + 0.18;
    v.controls.addEventListener("start", () => onrotate?.());
    // FXAA даёт предупреждение компилятора шейдеров на ANGLE; сглаживание обеспечивает pixelRatio.
    v.composer.removePass(v.fxaaPass);
    v.renderer.outputColorSpace = LinearSRGBColorSpace;
    v.playerWrapper.rotation.y = yaw;
    // Кадр рисуем прямо в холст, а не через промежуточный буфер EffectComposer:
    // у того буфера нет MSAA, и antialias контекста на краях не работал.
    const draw = () => v.renderer.render(v.scene, v.camera);
    tuneSkin = () => tuneModel(v.playerObject.skin, three, 64, 64);
    tuneCape = () => tuneModel(v.playerObject.cape, three, 64, 32);
    sv = skinview;
    viewer = v;
    if (import.meta.env.DEV) (window as unknown as { __phaseViewer?: SkinViewer }).__phaseViewer = v;

    // Размер холста, камера и кадр меняются в одном колбэке до отрисовки: без растянутого кадра и скачка зума.
    let lastW = 0;
    let lastH = 0;
    const fit = (width: number, height: number) => {
      const w = Math.round(width);
      const h = Math.round(height);
      if (w < MIN_SIDE || h < MIN_SIDE) return;
      // Плотность пикселей проверяем до сравнения размеров: окно могли перенести на монитор с другим DPI.
      const ratio = Math.min(window.devicePixelRatio || 1, 2);
      const ratioChanged = v.renderer.getPixelRatio() !== ratio;
      if (ratioChanged) v.pixelRatio = ratio;
      if (!ratioChanged && w === lastW && h === lastH) return;
      lastW = w;
      lastH = h;
      v.setSize(w, h);
      const z = zoom * Math.min(1, w / h / MIN_ASPECT);
      if (Math.abs(v.zoom - z) > 0.001) v.zoom = z;
      draw();
    };
    fit(rect.width, rect.height);

    frame = (dt) => {
      const w = v.playerWrapper;
      const diff = targetYaw - w.rotation.y;
      if (Math.abs(diff) > 0.0005) w.rotation.y = motion.reduced ? targetYaw : w.rotation.y + diff * Math.min(1, dt * 6);
      if (v.animation && !motion.reduced) v.animation.update(v.playerObject, dt);
      v.controls.update();
      draw();
    };
    const ro = new ResizeObserver(([entry]) => fit(entry.contentRect.width, entry.contentRect.height));
    ro.observe(host);
    // Смена DPI (другой монитор, масштаб Windows) не меняет размер элемента — ловим её по resize окна.
    const onWindowResize = () => fit(host.clientWidth, host.clientHeight);
    window.addEventListener("resize", onWindowResize);
    return () => {
      frame = null;
      ro.disconnect();
      window.removeEventListener("resize", onWindowResize);
      v.dispose();
      viewer = null;
    };
  }

  $effect(() => {
    const v = viewer;
    const src = skin;
    const model = slim ? "slim" : "default";
    if (!v || !src) return;
    v.loadSkin(src, { model })
      .then(() => {
        tuneSkin();
        shown = true;
      })
      .catch(() => {});
  });

  $effect(() => {
    const v = viewer;
    const src = cape;
    if (!v) return;
    if (src)
      v.loadCape(src, { backEquipment: "cape" })
        .then(() => tuneCape())
        .catch(() => {});
    else v.loadCape(null);
  });

  $effect(() => {
    const v = viewer;
    const lib = sv;
    if (!v || !lib) return;
    if (motion.reduced) {
      v.animation = null;
      return;
    }
    const anim = stance === "walk" ? new lib.WalkingAnimation() : new lib.IdleAnimation();
    anim.speed = stance === "walk" ? 0.75 : 1;
    v.animation = anim;
  });
</script>

<div class="viewer" bind:this={host}>
  <canvas bind:this={canvas} class:shown></canvas>
</div>

<style>
  .viewer {
    position: relative;
    width: 100%;
    height: 100%;
    min-height: 0;
  }
  canvas {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
    opacity: 0;
    transition: opacity 500ms var(--ease);
    cursor: grab;
    outline: none;
  }
  canvas:active {
    cursor: grabbing;
  }
  canvas.shown {
    opacity: 1;
  }
</style>
