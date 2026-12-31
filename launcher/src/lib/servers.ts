// Серверы из списка игрока: живой статус, его текст и порядок.
import { api, type ServerInfo, type ServerStatus } from "./api";
import { formatNumber } from "./format";
import { t } from "./i18n/index.svelte";

/**
 * Опрашивает серверы сразу и раз в минуту, пока окно видно. `null` — узнать не удалось.
 * Возвращает функцию, которая всё останавливает.
 */
export function watchServers(profileId: string, addresses: string[], got: (address: string, status: ServerStatus | null) => void): () => void {
  let alive = true;
  const ask = () => {
    if (document.hidden) return;
    for (const address of addresses) {
      api
        .serverStatus(profileId, address)
        .then((s) => alive && got(address, s))
        .catch(() => alive && got(address, null));
    }
  };
  ask();
  const timer = setInterval(ask, 60_000);
  document.addEventListener("visibilitychange", ask);
  return () => {
    alive = false;
    clearInterval(timer);
    document.removeEventListener("visibilitychange", ask);
  };
}

export function serverText(s: ServerStatus): string {
  if (!s.online) return t("play.srvOffline");
  const parts = [s.players !== null && s.maxPlayers !== null ? t("play.srvPlayers", { n: formatNumber(s.players), max: formatNumber(s.maxPlayers) }) : t("play.srvOnline")];
  if (s.pingMs !== null) parts.push(t("play.srvPing", { ms: s.pingMs }));
  return parts.join(" · ");
}

/** Адрес для сравнения: без регистра и порта по умолчанию. */
export function addressKey(address: string): string {
  return address.trim().toLowerCase().replace(/:25565$/, "");
}

/** Есть ли в списке другая запись с этим адресом. */
export function isTaken(servers: ServerInfo[], address: string, except: number | null): boolean {
  const key = addressKey(address);
  return servers.some((s) => s.index !== except && addressKey(s.address) === key);
}

/** Место в файле, куда встанет запись при сдвиге на шаг, или `null` на краю списка. */
export function neighbour(servers: ServerInfo[], index: number, step: -1 | 1): number | null {
  const at = servers.findIndex((s) => s.index === index);
  return at < 0 ? null : (servers[at + step]?.index ?? null);
}
