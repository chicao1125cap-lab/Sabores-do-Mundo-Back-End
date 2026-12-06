"""Gera a pasta catalogo/ (formato do dossiê técnico) a partir do artifact v42.

Uso:
    node ferramentas/extrair_do_artifact.cjs <artifact.html> /tmp/extraido.json
    python3 ferramentas/gerar_catalogo.py /tmp/extraido.json <pasta-build-do-artifact> catalogo/ [--fotos pasta]

<pasta-build-do-artifact> é a pasta build/ do pacote do front (tem en_base.py e en_rec_*.py, os textos em inglês).
--fotos: salva as fotos embutidas no artifact (WebP 360x480) como <pasta>/receitas/<id>.webp, no mesmo
formato do bucket público. A receita com foto ganha "photo": "receitas/<id>.webp" (o caminho no bucket, nunca
uma URL inteira: o endereço do servidor de fotos é configuração do front) e "photoCredit".

Regras: todo texto sai em {"pt": ..., "en": ...}; falta de tradução é erro (nada é inventado).
"""
import argparse
import base64
import glob
import importlib
import json
import os
import sys
from collections import defaultdict

IDIOMAS = ["pt", "en"]


def carregar_ingles(pasta):
    sys.path.insert(0, pasta)
    import en_base  # noqa: E402  (vem da pasta do build do artifact)
    receitas = {}
    for f in sorted(glob.glob(os.path.join(pasta, "en_rec_*.py"))):
        receitas.update(importlib.import_module(os.path.basename(f)[:-3]).R_EN)
    return en_base, receitas


def par(pt, en, onde):
    if pt is None:
        return None
    if en is None or (isinstance(en, str) and not en.strip()):
        raise SystemExit(f"falta tradução em inglês: {onde}")
    return {"pt": pt, "en": en}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("extraido")
    ap.add_argument("pasta_ingles")
    ap.add_argument("saida")
    ap.add_argument("--fotos")
    a = ap.parse_args()

    d = json.load(open(a.extraido, encoding="utf-8"))
    en, en_rec = carregar_ingles(a.pasta_ingles)
    os.makedirs(os.path.join(a.saida, "receitas"), exist_ok=True)

    culinaria = {c["country"]: c["summary"] for c in d["culinarias"]}
    paises = []
    for p in d["paises"]:
        item = {"code": p["code"], "continent": p["continent"], "name": par(p["namePt"], p["nameEn"], p["code"])}
        if p["code"] in culinaria:
            item["cuisineSummary"] = par(culinaria[p["code"]], en.CUISINES.get(p["code"]), "culinária " + p["code"])
        paises.append(item)

    categorias = [{"id": c["id"], "order": i, "icon": c.get("icon"),
                   "name": par(c["name"], en.CATEGORIES.get(c["id"]), "categoria " + c["id"])}
                  for i, c in enumerate(d["categorias"])]

    ingredientes = [{"id": i["id"], "aisle": i.get("aisle"), "meat": i["meat"], "animal": i["animal"],
                     "gluten": i["gluten"], "allergens": i["allergens"],
                     "name": par(i["name"], en.INGREDIENTS.get(i["id"]), "ingrediente " + i["id"])}
                    for i in d["ingredientes"]]

    por_pais = defaultdict(list)
    fotos = 0
    for r in d["receitas"]:
        e = en_rec.get(r["id"])
        if not e:
            raise SystemExit("receita sem inglês: " + r["id"])
        notas = e.get("notes") or [None] * len(r["ingredients"])
        if len(notas) != len(r["ingredients"]):
            raise SystemExit("notas em inglês fora de ordem: " + r["id"])
        if len(e["steps"]) != len(r["steps"]) or len(e["tips"]) != len(r["tips"]):
            raise SystemExit("passos ou dicas em inglês fora de ordem: " + r["id"])
        ings = []
        for x, nota_en in zip(r["ingredients"], notas):
            y = {"id": x["id"], "unit": x["unit"]}
            if x.get("qty") is not None:
                y["qty"] = x["qty"]
            if x.get("note"):
                y["note"] = par(x["note"], nota_en, f"nota de {x['id']} em {r['id']}")
            if x.get("optional"):
                y["optional"] = True
            ings.append(y)
        item = {
            "id": r["id"], "category": r["category"],
            "servings": r["servings"], "prepMinutes": r["prepMinutes"], "cookMinutes": r["cookMinutes"],
            "difficulty": r["difficulty"], "popularity": r.get("popularity", 0), "featured": bool(r.get("featured")),
            "exclusivaAssinante": False, "emoji": r.get("emoji"), "dietaryTags": r.get("dietaryTags", []),
            "name": par(r["name"], e["name"], r["id"]),
            "description": par(r["description"], e["description"], r["id"] + " descrição"),
            "culturalContext": par(r["culturalContext"], e["culturalContext"], r["id"] + " contexto"),
            "ingredients": ings,
            "steps": [par(pt, en_, f"{r['id']} passo {i + 1}") for i, (pt, en_) in enumerate(zip(r["steps"], e["steps"]))],
            "tips": [par(pt, en_, f"{r['id']} dica {i + 1}") for i, (pt, en_) in enumerate(zip(r["tips"], e["tips"]))],
            "nutrition": None,
            "photo": None,   # preenchido abaixo quando a receita tem foto
            "sources": r["sources"],
        }
        if r.get("region"):
            item["region"] = {"pt": r["region"], "en": e.get("region") or r["region"]}
        if (r.get("imageUrl") or "").startswith("data:image/webp;base64,") and a.fotos:
            os.makedirs(os.path.join(a.fotos, "receitas"), exist_ok=True)
            with open(os.path.join(a.fotos, "receitas", r["id"] + ".webp"), "wb") as f:
                f.write(base64.b64decode(r["imageUrl"].split(",", 1)[1]))
            # Miniatura que a lista de países do front pede (<id>-sm.webp). Precisa do Pillow.
            from PIL import Image
            with Image.open(os.path.join(a.fotos, "receitas", r["id"] + ".webp")) as im:
                im.thumbnail((180, 240))
                im.save(os.path.join(a.fotos, "receitas", r["id"] + "-sm.webp"), "WEBP", quality=78)
            item["photo"] = "receitas/" + r["id"] + ".webp"
            item["photoCredit"] = {"pt": "Imagem ilustrativa gerada por inteligência artificial",
                                   "en": "Illustrative image generated by artificial intelligence"}
            fotos += 1
        elif a.fotos and os.path.exists(os.path.join(a.fotos, "receitas", r["id"] + ".webp")):
            # Desde a v43 o artifact não embute mais as fotos: vale a que já está na pasta do bucket.
            item["photo"] = "receitas/" + r["id"] + ".webp"
            item["photoCredit"] = {"pt": "Imagem ilustrativa gerada por inteligência artificial",
                                   "en": "Illustrative image generated by artificial intelligence"}
            fotos += 1
        por_pais[r["country"]].append(item)

    def gravar(nome, dados):
        with open(os.path.join(a.saida, nome), "w", encoding="utf-8") as f:
            json.dump(dados, f, ensure_ascii=False, indent=1)

    gravar("versao.json", {"versao": 3, "idiomas": IDIOMAS})   # v3: 2.000 receitas (lotes 7 a 14, front v52). Conteúdo mudou = versão nova
    gravar("paises.json", paises)
    gravar("categorias.json", categorias)
    gravar("ingredientes.json", ingredientes)
    for pais, lista in sorted(por_pais.items()):
        gravar(os.path.join("receitas", pais.lower() + ".json"), {"country": pais, "recipes": lista})
    total = sum(len(v) for v in por_pais.values())
    print(f"receitas {total} em {len(por_pais)} países; ingredientes {len(ingredientes)}; "
          f"categorias {len(categorias)}; países {len(paises)}; fotos salvas {fotos}")


if __name__ == "__main__":
    main()
