import { describe, expect, it } from "vitest";
import { lienArticle, lireIdArticle, lireRoute } from "./router";

describe("lireIdArticle", () => {
  it("lit l'identifiant de #/article/{id}", () => {
    expect(lireIdArticle("#/article/12")).toBe(12);
    expect(lireIdArticle("#article/7/")).toBe(7);
    expect(lireRoute("#/article/12")).toBe("article");
  });

  it.each(["", "#/", "#/article", "#/article/", "#/article/0", "#/article/012", "#/article/-3", "#/article/abc", "#/article/1.5", "#/article/3/photos", "#/vendre/3", "#/article/123456789012345678"])(
    "ignore %s",
    (hash) => {
      expect(lireIdArticle(hash)).toBeNull();
    },
  );

  it("construit le lien d'une fiche", () => {
    expect(lienArticle(42)).toBe("#/article/42");
    expect(lireIdArticle(lienArticle(42))).toBe(42);
  });
});
