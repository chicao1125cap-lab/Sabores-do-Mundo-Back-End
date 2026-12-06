"""Confere o catálogo com as MESMAS regras do ImportadorDoCatalogo.java, sem precisar subir o Java.

Uso: python3 ferramentas/validar_catalogo.py catalogo
Sai com erro (código 1) e lista os problemas se algo não passaria na importação.
"""
import glob
import json
import re
import sys

SLUG = re.compile(r"[a-z0-9][a-z0-9-]{0,79}")
PAIS = re.compile(r"[A-Z]{2}")
FOTO = re.compile(r"receitas/[a-z0-9][a-z0-9-]{0,79}\.webp")
IDIOMAS_CONHECIDOS = {"pt", "en"}


def main(pasta):
    erros = []
    ler = lambda n: json.load(open(f"{pasta}/{n}", encoding="utf-8"))
    versao = ler("versao.json")
    idiomas = versao.get("idiomas") or []
    if not isinstance(versao.get("versao"), int) or versao["versao"] <= 0:
        erros.append("versao.json: 'versao' precisa ser maior que zero")
    if not idiomas or not set(idiomas) <= IDIOMAS_CONHECIDOS:
        erros.append("versao.json: idiomas desconhecidos")

    def traducao(n, onde):
        if not isinstance(n, dict):
            erros.append(f"{onde}: precisa ser {{pt, en}}")
            return
        for i in idiomas:
            if not str(n.get(i) or "").strip():
                erros.append(f"{onde}: falta o texto em '{i}'")

    def em_tudo(n, onde):
        if isinstance(n, dict) and n and set(n) <= IDIOMAS_CONHECIDOS:
            traducao(n, onde)
        elif isinstance(n, dict):
            for v in n.values():
                em_tudo(v, onde)
        elif isinstance(n, list):
            for v in n:
                em_tudo(v, onde)

    paises, cats, ings = ler("paises.json"), ler("categorias.json"), ler("ingredientes.json")
    cod = {p["code"] for p in paises}
    for p in paises:
        if not PAIS.fullmatch(p["code"]) or not str(p.get("continent") or "").strip():
            erros.append(f"país inválido {p['code']}")
        traducao(p.get("name"), f"país {p['code']}")
    idc = {c["id"] for c in cats}
    idi = {i["id"] for i in ings}
    for x, nome in [(c, "categoria") for c in cats] + [(i, "ingrediente") for i in ings]:
        if not SLUG.fullmatch(x["id"]):
            erros.append(f"{nome} id inválido {x['id']}")
        traducao(x.get("name"), f"{nome} {x['id']}")
    for lst, nome in ((paises, "paises"), (cats, "categorias"), (ings, "ingredientes")):
        em_tudo(lst, nome)
    vistos = set()
    total = 0
    for f in sorted(glob.glob(f"{pasta}/receitas/*.json")):
        arq = json.load(open(f, encoding="utf-8"))
        pais = arq.get("country")
        if pais not in cod:
            erros.append(f"{f}: país desconhecido {pais}")
        for r in arq["recipes"]:
            total += 1
            onde = f"receita {r.get('id')} ({pais})"
            if not SLUG.fullmatch(str(r.get("id"))):
                erros.append(f"{onde}: id inválido")
            if r["id"] in vistos:
                erros.append(f"receita repetida {r['id']}")
            vistos.add(r["id"])
            if r.get("category") not in idc:
                erros.append(f"{onde}: categoria desconhecida")
            if not (r.get("servings") or 0) > 0:
                erros.append(f"{onde}: porções")
            if (r.get("prepMinutes") if r.get("prepMinutes") is not None else -1) < 0 or (r.get("cookMinutes") if r.get("cookMinutes") is not None else -1) < 0:
                erros.append(f"{onde}: tempo inválido")
            if r.get("difficulty") not in ("EASY", "MEDIUM", "HARD"):
                erros.append(f"{onde}: dificuldade")
            traducao(r.get("name"), onde + ".name")
            traducao(r.get("description"), onde + ".description")
            if not r.get("ingredients"):
                erros.append(f"{onde}: sem ingredientes")
            for x in r.get("ingredients") or []:
                if x.get("id") not in idi:
                    erros.append(f"{onde}: ingrediente desconhecido {x.get('id')}")
                if not str(x.get("unit") or "").strip():
                    erros.append(f"{onde}: ingrediente sem unidade {x.get('id')}")
                if x.get("qty") is not None and x["qty"] <= 0:
                    erros.append(f"{onde}: quantidade inválida {x.get('id')}")
            if not r.get("steps"):
                erros.append(f"{onde}: sem passos")
            if not r.get("sources"):
                erros.append(f"{onde}: sem fonte")
            if r.get("photo") is not None:
                if not FOTO.fullmatch(r["photo"]):
                    erros.append(f"{onde}: photo inválida")
                traducao(r.get("photoCredit"), onde + ".photoCredit")
            em_tudo(r, onde)
    for e in erros[:30]:
        print("ERRO", e)
    print(f"{total} receitas, {len(idi)} ingredientes, {len(cod)} países, versão {versao.get('versao')}: {len(erros)} erro(s)")
    sys.exit(1 if erros else 0)


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "catalogo")
