// @vitest-environment jsdom

import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, describe, expect, it } from "vitest";
import { Admin } from "./Admin";
import { Messagerie } from "./Messagerie";
import { Paiement } from "./Paiement";

afterEach(cleanup);

function ecrireEtEnvoyer(texte: string) {
  fireEvent.change(screen.getByLabelText("Ton message"), { target: { value: texte } });
  fireEvent.click(screen.getByRole("button", { name: "Envoyer" }));
}

describe("Messagerie modérée", () => {
  it("envoie un message normal", () => {
    render(<Messagerie />);
    ecrireEtEnvoyer("Je peux passer la récupérer au salon ?");

    const fil = screen.getByRole("log");
    expect(within(fil).getByText("Je peux passer la récupérer au salon ?")).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("bloque un numéro de téléphone et ne l'affiche pas", () => {
    render(<Messagerie />);
    ecrireEtEnvoyer("Appelle-moi au 06 12 34 56 78");

    expect(screen.getByRole("alert")).toHaveTextContent("un numéro de téléphone");
    expect(within(screen.getByRole("log")).queryByText(/06 12 34 56 78/)).not.toBeInTheDocument();
  });

  it("bloque une adresse email", () => {
    render(<Messagerie />);
    ecrireEtEnvoyer("mon mail : badr@exemple.fr");
    expect(screen.getByRole("alert")).toHaveTextContent("une adresse email");
  });
});

describe("Paiement", () => {
  it("recalcule le total selon le mode de livraison", () => {
    render(<Paiement />);
    expect(screen.getByTestId("total")).toHaveTextContent("428,90 €");

    fireEvent.click(screen.getByRole("radio", { name: /main propre/i }));
    expect(screen.getByTestId("total")).toHaveTextContent("420,00 €");
  });
});

describe("Back-office", () => {
  it("retire une annonce de la file une fois traitée", () => {
    render(<Admin />);
    expect(screen.getAllByRole("button", { name: /^approuver/i })).toHaveLength(4);

    fireEvent.click(screen.getByRole("button", { name: "Refuser Lot cassettes VHS Disney" }));

    expect(screen.getAllByRole("button", { name: /^approuver/i })).toHaveLength(3);
    expect(screen.getByRole("status")).toHaveTextContent("« Lot cassettes VHS Disney » refusée");
  });
});
