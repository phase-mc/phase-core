import type { Accent } from "./api/types";

/** Темы акцента «Терминатора» — те же цвета, что в app.css и в моде. */
export const ACCENTS: { id: Accent; color: string }[] = [
  { id: "sun", color: "#F2B65A" },
  { id: "ice", color: "#9AD1FF" },
  { id: "mint", color: "#7FE0B5" },
  { id: "coral", color: "#FF8A70" },
  { id: "bone", color: "#EDE9E1" },
];
