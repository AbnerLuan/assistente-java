"""Spec F2a, CAF2.13: deploy/vps/voltar-f2a.sql (a volta da V4 e da V5 para a imagem anterior) cobre tudo que a V4 e a V5 fecharam.

Sem banco: o arquivo é lido e conferido contra as migrações (as 27 tabelas de negócio, o RLS, o DEFAULT e as chaves únicas). A prova com
banco (a imagem anterior grava sobre o schema depois da volta) está no VoltaDaF2aTest do Java.
"""
import re
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
VOLTA = (RAIZ / "deploy" / "vps" / "voltar-f2a.sql").read_text(encoding="utf-8")
V4 = (RAIZ / "src" / "main" / "resources" / "db" / "migration" / "V4__cliente_e_tenant.sql").read_text(encoding="utf-8")
V5 = (RAIZ / "src" / "main" / "resources" / "db" / "migration" / "V5__rls.sql").read_text(encoding="utf-8")


def sem_comentarios(sql):
    return "\n".join(linha for linha in sql.splitlines() if not linha.lstrip().startswith("--"))


class CAF2_13_VoltaDaF2a(unittest.TestCase):
    def test_a_volta_desliga_o_rls_de_toda_tabela_que_a_v5_ligou(self):
        ligadas = set(re.findall(r"ALTER TABLE (\w+) ENABLE ROW LEVEL SECURITY", V5))
        self.assertEqual(len(ligadas), 28, "27 tabelas de negócio e cliente")
        corpo = sem_comentarios(VOLTA)
        for tabela in ligadas:
            self.assertIn(f"ALTER TABLE {tabela} NO FORCE ROW LEVEL SECURITY;", corpo, tabela)
            self.assertIn(f"ALTER TABLE {tabela} DISABLE ROW LEVEL SECURITY;", corpo, tabela)

    def test_a_volta_poe_default_1_em_toda_tabela_com_tenant_id(self):
        com_tenant = set(re.findall(r"ALTER TABLE (\w+) ADD COLUMN tenant_id", V4))
        self.assertEqual(len(com_tenant), 27)
        corpo = sem_comentarios(VOLTA)
        for tabela in com_tenant:
            self.assertIn(f"ALTER TABLE {tabela} ALTER COLUMN tenant_id SET DEFAULT 1;", corpo, tabela)

    def test_a_volta_recria_as_chaves_unicas_que_a_v4_trocou(self):
        corpo = sem_comentarios(VOLTA)
        esperadas = [
            "ON admin (jid)", "ON agente (nome)", "ON servico (nome)", "ON central_lembrete (pendencia_id, lembrar_em)",
            "ON central_revisao (competencia, gerada_em)", "ON atendimento_envio_lote (chave)", "ON atendimento_envio_painel (chave)",
            "ON atendimento_config (papel) WHERE papel = 'comandos'", "ON numero (principal) WHERE principal",
        ]
        for trecho in esperadas:
            self.assertIn(trecho, corpo)
        # as chaves que a V4 trocou: cada uma tem a de volta
        self.assertEqual(len(re.findall(r"CREATE UNIQUE INDEX", corpo)), len(esperadas))

    def test_a_volta_e_uma_transacao_e_nao_apaga_dado_nem_estrutura(self):
        corpo = sem_comentarios(VOLTA)
        self.assertTrue(corpo.strip().startswith("BEGIN;"))
        self.assertTrue(corpo.strip().endswith("COMMIT;"))
        for proibido in ("DROP TABLE", "DROP COLUMN", "DELETE FROM", "TRUNCATE", "DROP SCHEMA", "DROP CONSTRAINT"):
            self.assertNotIn(proibido, corpo.upper())


if __name__ == "__main__":
    unittest.main()
