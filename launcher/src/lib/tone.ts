// Тон профиля или ника — из тем акцента «Реголит», без фиолетового и неона.
// Оттенок 0..360 отображается на ближайший тёплый/холодный тон палитры; сиреневые — в «Кость».
export const TONES = {
  sun: "#F2B65A",
  ice: "#9AD1FF",
  mint: "#7FE0B5",
  coral: "#FF8A70",
  bone: "#EDE9E1",
} as const;

export function toneOf(hue: number): string {
  const h = Number.isFinite(hue) ? ((Math.round(hue) % 360) + 360) % 360 : 0;
  if (h < 22 || h >= 330) return TONES.coral;
  if (h < 90) return TONES.sun;
  if (h < 185) return TONES.mint;
  if (h < 250) return TONES.ice;
  return TONES.bone;
}
