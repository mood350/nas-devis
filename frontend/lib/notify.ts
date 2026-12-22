/** Message qui suit l'utilisateur d'une page a l'autre (affiche par components/notice.tsx). */
export type Notice = { text: string; error?: boolean; link?: { href: string; label: string } };
export const notify = (n: Notice) => window.dispatchEvent(new CustomEvent<Notice>("notice", { detail: n }));

/** Des donnees ont change hors de la page affichee : les listes (useLoad) se rechargent. */
export const dataChanged = () => window.dispatchEvent(new Event("data-changed"));
