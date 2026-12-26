"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import type { Notice as Message } from "@/lib/notify";
import { Messages } from "./ui";

/** Presentes sur toutes les pages : les messages qui survivent a la navigation, et la protection des champs chiffres. */
export function Notice() {
  const [notice, setNotice] = useState<Message | null>(null);

  useEffect(() => {
    const show = (e: Event) => setNotice((e as CustomEvent<Message>).detail);
    // la molette au-dessus d'un champ chiffre actif changeait la quantite ou le prix sans qu'on le voie
    const wheel = () => {
      const field = document.activeElement;
      if (field instanceof HTMLInputElement && field.type === "number") field.blur();
    };
    window.addEventListener("notice", show);
    window.addEventListener("wheel", wheel, { passive: true });
    return () => {
      window.removeEventListener("notice", show);
      window.removeEventListener("wheel", wheel);
    };
  }, []);

  if (!notice) return null;
  const content = (
    <>
      {notice.text}{" "}
      {notice.link && (
        <Link href={notice.link.href} className="font-semibold underline" onClick={() => setNotice(null)}>
          {notice.link.label}
        </Link>
      )}
    </>
  );
  return <Messages error={notice.error ? content : null} ok={notice.error ? null : content} id={notice.text} />;
}
