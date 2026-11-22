#!/usr/bin/env python3
"""Divide as classes de teste do Maven em shards estaveis para o job `backend` do CI (spec 18f).

Uso:
  ci_shards.py classes N I           classes (nome completo, separadas por virgula) do shard I de N (I de 1 a N): vai em -Dtest=
  ci_shards.py particao N            confere que os N shards sao disjuntos e que a uniao e todas as classes descobertas
  ci_shards.py tempos [pasta]       regrava scripts/ci_tempos.json com o tempo por classe dos relatorios do surefire
  ci_shards.py conferir N I [pasta]  confere que cada classe do shard I tem relatorio do surefire em `pasta` (padrao target/surefire-reports)

Descoberta: os mesmos padroes do surefire (Test*.java, *Test.java, *Tests.java, *TestCase.java) em src/test/java, sem as
classes abstratas (o surefire as ignora). A divisao e gulosa (maior peso primeiro) por TEMPO medido em scripts/ci_tempos.json
(classe -> segundos, do surefire; inclui o custo de subir o contexto Spring da classe); classe sem tempo conhecido pesa a
mediana dos conhecidos. Desempate pelo nome: so depende do conteudo do commit, entao todos os shards calculam a mesma
particao. Para atualizar os tempos: ci_shards.py tempos [pasta] regrava o JSON a partir dos relatorios do surefire. So stdlib.
"""
import fnmatch
import json
import re
import statistics
import sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[1]
PADROES = ("Test*.java", "*Test.java", "*Tests.java", "*TestCase.java")


def carregar_tempos(raiz=RAIZ):
    """{classe: segundos}; vazio se o arquivo nao existir."""
    arq = Path(raiz) / "scripts" / "ci_tempos.json"
    return json.loads(arq.read_text(encoding="utf-8")) if arq.exists() else {}


def descobrir(raiz=RAIZ):
    """[(nome completo, peso em segundos)] das classes que o surefire executaria; sem tempo conhecido = mediana."""
    tempos = carregar_tempos(raiz)
    mediana = statistics.median(tempos.values()) if tempos else 1.0
    base = Path(raiz) / "src" / "test" / "java"
    achadas = []
    for arq in sorted(base.rglob("*.java")):
        if not any(fnmatch.fnmatch(arq.name, p) for p in PADROES):
            continue
        texto = arq.read_text(encoding="utf-8")
        simples = arq.stem
        if re.search(r"\babstract\s+(?:\w+\s+)*class\s+" + re.escape(simples) + r"\b", texto):
            continue
        nome = ".".join(arq.relative_to(base).with_suffix("").parts)
        achadas.append((nome, float(tempos.get(nome, mediana))))
    return achadas


def repartir(classes, n):
    """Lista de n listas de nomes. Gulosa: a maior classe vai para o shard mais leve (desempate: menor indice)."""
    if n < 1:
        raise ValueError("n deve ser >= 1")
    shards = [[] for _ in range(n)]
    pesos = [0.0] * n
    for nome, tamanho in sorted(classes, key=lambda c: (-c[1], c[0])):
        i = min(range(n), key=lambda k: (pesos[k], k))
        shards[i].append(nome)
        pesos[i] += tamanho
    return [sorted(s) for s in shards]


def do_shard(classes, n, i):
    if not 1 <= i <= n:
        raise ValueError("i deve estar entre 1 e n")
    return repartir(classes, n)[i - 1]


def conferir_particao(classes, n):
    """Levanta AssertionError se os shards nao forem uma particao exata das classes."""
    shards = repartir(classes, n)
    todas = [c for s in shards for c in s]
    nomes = [c[0] for c in classes]
    assert len(todas) == len(set(todas)), "classe em mais de um shard"
    assert sorted(todas) == sorted(nomes), "a uniao dos shards difere das classes descobertas"
    assert nomes, "nenhuma classe de teste descoberta"
    return [len(s) for s in shards]


def classes_com_relatorio(pasta):
    nomes = set()
    for arq in Path(pasta).glob("TEST-*.xml"):
        nomes.add(arq.stem[len("TEST-"):].split("$")[0])
    return nomes


def conferir_relatorios(classes, n, i, pasta):
    """Classes do shard sem relatorio (ou seja, que nao rodaram)."""
    return sorted(set(do_shard(classes, n, i)) - classes_com_relatorio(pasta))


def tempos_dos_relatorios(pasta):
    import xml.etree.ElementTree as ET
    tempos = {}
    for arq in Path(pasta).glob("TEST-*.xml"):
        r = ET.parse(arq).getroot()
        nome = r.get("name").split("$")[0]
        tempos[nome] = round(tempos.get(nome, 0.0) + float(r.get("time")), 1)
    return dict(sorted(tempos.items()))


def main(argv):
    if len(argv) >= 2 and argv[1] == "tempos":
        t = tempos_dos_relatorios(argv[2] if len(argv) > 2 else "target/surefire-reports")
        (RAIZ / "scripts" / "ci_tempos.json").write_text(json.dumps(t, indent=1) + "\n", encoding="utf-8")
        print(f"{len(t)} classes gravadas em scripts/ci_tempos.json")
        return 0
    if len(argv) < 3:
        print(__doc__)
        return 2
    cmd, n = argv[1], int(argv[2])
    classes = descobrir()
    if cmd == "classes":
        print(",".join(do_shard(classes, n, int(argv[3]))))
        return 0
    if cmd == "particao":
        tamanhos = conferir_particao(classes, n)
        print(f"{len(classes)} classes em {n} shards: {tamanhos}")
        return 0
    if cmd == "conferir":
        i = int(argv[3])
        pasta = argv[4] if len(argv) > 4 else "target/surefire-reports"
        previstas = len(do_shard(classes, n, i))
        faltam = conferir_relatorios(classes, n, i, pasta)
        print(f"shard {i}/{n}: {previstas - len(faltam)} de {previstas} classes com relatorio")
        for f in faltam:
            print(f"::error::classe sem relatorio (nao rodou): {f}")
        return 1 if faltam else 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
