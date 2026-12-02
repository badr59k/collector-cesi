// @vitest-environment jsdom

import { render, screen } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { describe, expect, it } from "vitest";
import App from "./App";

describe("App", () => {
  it("affiche le titre et la description de Collector", () => {
    // Simule l'affichage du composant React.
    render(<App />);

    // Verifie que le titre correspond a la valeur attendue.
    expect(
      screen.getByRole("heading", { name: "Collector" }),
    ).toBeInTheDocument();

    // Verifie que la description est correcte.
    expect(
      screen.getByText(
        "La marketplace des passionnés de cartes de collection.",
      ),
    ).toBeInTheDocument();
  });
});
