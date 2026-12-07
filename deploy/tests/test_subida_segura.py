"""Spec vistoria X3 e X4: pre-voo antes da troca (CAX3.2), monitor a cada minuto com limite de reinicios (CAX3.4, CAX3.5) e o pre-voo na prova.

docker, git, flock e curl FALSOS (falsos_f1c.py e falsos18d.py). Nada de rede, de ssh nem de .env real.
"""
import re
import time
import unittest
from datetime import datetime

from falsos import RAIZ, SHA, VPS, WORKFLOW, ler
from falsos18d import HC_MONITOR, Ambiente18d, TesteComBash
from falsos_f1c import JAVA_SHA, Troca

ATEND = "assistente-java-atendimento"


def tags_de_troca(a):
    """As chamadas de tag que mexem no :atual/:anterior (o :pre-voo e uma tag auxiliar da imagem nova, que sai ao fim)."""
    return [l for l in a.chamadas("docker") if re.search(r" docker (image )?tag ", l) and "pre-voo" not in l]


def sobes(a):
    return [l for l in a.chamadas("docker") if re.search(r" compose .* up ", l + " ")]


class CAX3_2_PreVoo(Troca):
    def no_postgres(self, atendimento=True):
        """O primeiro deploy migra o SQLite; a partir dele as instalacoes ja estao no PostgreSQL (o pre-voo vale)."""
        a = self.preparar(atendimento=atendimento)
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        # o que esta no ar agora: identidades que o teste reconhece
        for nome, ident in (("assistente-java:atual", "JAVA-NO-AR"), ("assistente-java:anterior", "JAVA-ANTERIOR-NO-AR"),
                            ("assistente-transcritor:atual", "TR-NO-AR"), ("assistente-transcritor:anterior", "TR-ANTERIOR-NO-AR")):
            a.imagem(nome, ident)
        a.log.write_text("", encoding="utf-8")
        (a.dir / "eventos").write_text("", encoding="utf-8")
        return a

    def test_CAX3_2_reprovado_nao_sobe_nem_troca_tag_e_diz_o_estado(self):
        for reprova in ("assistente-java", ATEND):
            with self.subTest(reprova=reprova):
                a = self.no_postgres()
                r = self.deploy(a, FAKE_PREVOO_FALHA=reprova)
                self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
                self.assertIn("ESTADO=recusado-no-pre-voo", r.stdout)
                self.assertNotIn("ESTADO=trocado", r.stdout)
                self.assertIn("sem RLS ligada e forçada", r.stdout)
                self.assertEqual(sobes(a), [])
                self.assertEqual(tags_de_troca(a), [])
                self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-NO-AR")
                self.assertEqual(a.identidade("assistente-java:anterior"), "JAVA-ANTERIOR-NO-AR")
                self.assertEqual(a.identidade("assistente-transcritor:atual"), "TR-NO-AR")
                ev = self.eventos(a)
                self.assertEqual([e for e in ev if e.startswith(("UP", "STOP"))], [])
                # a versao no ar segue rodando (o falso guarda a identidade com que o servico subiu)
                self.assertEqual(self.rodando(a), JAVA_SHA)

    def test_CAX3_2_aprovado_roda_antes_do_up_para_cada_instalacao_com_a_imagem_nova(self):
        a = self.no_postgres()
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("ESTADO=trocado", r.stdout)
        ev = self.eventos(a)
        self.assertEqual([e for e in ev if e.startswith("PREVOO")], ["PREVOO assistente-java tag=pre-voo", f"PREVOO {ATEND} tag=pre-voo"])
        ultimo_prevoo = max(i for i, e in enumerate(ev) if e.startswith("PREVOO"))
        primeiro_up = min(i for i, e in enumerate(ev) if e.startswith("UP"))
        self.assertLess(ultimo_prevoo, primeiro_up, ev)
        # antes de trocar qualquer tag do :atual/:anterior
        linhas = a.chamadas("docker")
        i_prevoo = max(i for i, l in enumerate(linhas) if "PreVooCli" in l)
        i_troca = min(i for i, l in enumerate(linhas) if re.search(r" docker (image )?tag ", l) and ":atual" in l)
        self.assertLess(i_prevoo, i_troca)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)

    def test_CAX3_2_o_pre_voo_usa_o_servico_do_compose_sem_dependencias_e_sem_senha_em_argumento(self):
        a = self.no_postgres()
        self.assertEqual(self.deploy(a).returncode, 0)
        runs = [l for l in a.chamadas("docker") if "PreVooCli" in l]
        self.assertEqual(len(runs), 2, runs)
        for l in runs:
            self.assertRegex(l, r" run --rm --no-deps -T --entrypoint java ")
            self.assertIn("org.springframework.boot.loader.launch.PropertiesLauncher", l)
            self.assertIn("-Dloader.main=br.com.confirmia.assistente.base.cliente.PreVooCli", l)
        for senha in ("sintetica",):
            self.assertNotIn(senha, "\n".join(runs))

    def test_CAX3_2_atendimento_desligado_nao_roda_pre_voo_dele(self):
        a = self.no_postgres(atendimento=False)
        self.assertEqual(self.deploy(a).returncode, 0)
        self.assertEqual([e for e in self.eventos(a) if e.startswith("PREVOO")], ["PREVOO assistente-java tag=pre-voo"])

    def test_CAX3_2_o_deploy_que_migra_do_sqlite_nao_roda_pre_voo_na_instalacao_sem_banco(self):
        a = self.preparar()
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual([e for e in self.eventos(a) if e.startswith("PREVOO")], [])

    def test_CAX3_2_a_tag_auxiliar_sai_no_fim(self):
        a = self.no_postgres()
        self.assertEqual(self.deploy(a).returncode, 0)
        self.assertTrue(any(re.search(r" docker image (rm|remove) .*assistente-java:pre-voo", l) for l in a.chamadas("docker")))

    def test_CAX3_2_script_roda_o_pre_voo_antes_do_primeiro_up_e_do_retag(self):
        t = ler(VPS / "atualizar-java.sh")
        self.assertIn("recusado-no-pre-voo", t)
        corpo = t[t.index("principal() {"):t.index("# As funções da troca do banco")]
        self.assertLess(corpo.index("pre_voo"), corpo.index('docker image tag "$IMG_JAVA_GHCR:$sha" "$IMG_JAVA_LOCAL:atual"'))
        self.assertLess(corpo.index("pre_voo"), corpo.index("compose up"))


class Achado5_Formato(unittest.TestCase):
    """O pre_voo usa continuacao de linha e barra-n de verdade (nada de quebra literal dentro do printf nem espacos no lugar da barra)."""

    def test_pre_voo_sem_quebra_literal_nem_continuacao_perdida(self):
        b = chr(92)
        t = ler(VPS / "atualizar-java.sh")
        corpo = t[t.index("pre_voo() {"):t.index("# As funções da troca do banco")]
        self.assertIn("printf '%s" + b + "n' \"$saida\"", corpo)
        self.assertNotIn("printf '%s'", corpo)
        self.assertNotIn("printf '%s" + chr(10) + "'", corpo)
        self.assertNotRegex(corpo, r"\S {8,}\S")
        self.assertIn("-Xmx192m " + b + chr(10), corpo)


class CAX3_2_NaProva(unittest.TestCase):
    def test_a_prova_das_imagens_roda_o_pre_voo_na_imagem(self):
        t = ler(WORKFLOW)
        self.assertIn("-Dloader.main=br.com.confirmia.assistente.base.cliente.PreVooCli", t)
        # depois de a aplicacao estar de pe (o EquipeCli da prova) e antes do stop de 75 s
        self.assertLess(t.index("EquipeCli"), t.index("PreVooCli"))
        self.assertLess(t.index("PreVooCli"), t.index("docker stop -t 75"))
        linha = next(l for l in t.splitlines() if "PreVooCli" in l)
        self.assertIn("|| falhou", linha)


class BaseMonitor(TesteComBash):
    def preparar(self):
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca()
        return a

    def rodar(self, a, **env):
        return a.rodar(a.vps("monitorar.sh"), env=env)

    def fails(self, a):
        return [l for l in a.chamadas() if l.startswith("curl ") and f"{HC_MONITOR}/fail" in l]

    def paradas(self, a):
        return [l for l in a.chamadas("docker") if re.search(r" compose .* stop ", l + " ")]


class CAX3_4_LacoDeReinicio(BaseMonitor):
    def test_5_reinicios_param_o_servico_registram_e_pingam_fail(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_REINICIOS="assistente-java/assistente-java=5")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        paradas = self.paradas(a)
        self.assertEqual(len(paradas), 1, paradas)
        self.assertTrue(paradas[0].rstrip().endswith("stop assistente-java"), paradas)
        self.assertIn("assistente-java: parado depois de 5 reinícios", r.stdout)
        fail = self.fails(a)
        self.assertTrue(fail, a.chamadas())
        self.assertIn("parado depois de 5 reinícios", fail[0])

    def test_mais_de_5_tambem_para(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_REINICIOS="assistente-java/assistente-java=12")
        self.assertEqual(r.returncode, 1)
        self.assertIn("parado depois de 12 reinícios", r.stdout)
        self.assertEqual(len(self.paradas(a)), 1)

    def test_4_reinicios_nao_param(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_REINICIOS="assistente-java/assistente-java=4")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.paradas(a), [])
        self.assertEqual(self.fails(a), [])

    def test_o_atendimento_ligado_tambem_e_vigiado(self):
        a = self.preparar()
        (a.pasta / ".atendimento").write_text(f"ligado {datetime.now().astimezone().isoformat()} abc\n", encoding="utf-8", newline="\n")
        r = self.rodar(a, FAKE_REINICIOS=f"assistente-java/{ATEND}=7")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertTrue(self.paradas(a)[0].rstrip().endswith(f"stop {ATEND}"), self.paradas(a))
        self.assertIn(f"{ATEND}: parado depois de 7 reinícios", r.stdout)

    def test_so_o_app_e_parado_nao_a_evolution_nem_o_postgres(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_REINICIOS="assistente-java/evolution=9,assistente-java/postgres=9,assistente-java/transcritor=9")
        self.assertEqual(self.paradas(a), [], r.stdout)

    def test_o_script_diz_o_limite_e_o_cron_e_de_um_minuto(self):
        t = ler(VPS / "monitorar.sh")
        self.assertRegex(t, r"(?m)^#\s+\* \* \* \* \* /opt/assistente-java/deploy/vps/monitorar\.sh")
        self.assertNotIn("*/5 * * * * /opt/assistente-java", t)
        self.assertIn("RestartCount", t)
        readme = ler(VPS / "README.md")
        self.assertRegex(readme, r"(?m)^\* \* \* \* \* /opt/assistente-java/deploy/vps/monitorar\.sh")
        self.assertNotIn("*/5 * * * * /opt/assistente-java/deploy/vps/monitorar.sh", readme)


class CAX3_5_Conflito440ACadaMinuto(BaseMonitor):
    def reinicios(self, a):
        return [l for l in a.chamadas("docker") if " restart evolution" in l]

    def logs(self, a):
        return [l for l in a.chamadas("docker") if re.search(r" compose .* logs ", l + " ") and "evolution" in l]

    def test_logo_depois_de_um_restart_conta_so_desde_a_marca_e_nao_reinicia_de_novo(self):
        a = self.preparar()
        a.marca.write_text(str(int(time.time()) - 120), encoding="utf-8")
        r = self.rodar(a, FAKE_440="60")
        self.assertEqual(self.reinicios(a), [], r.stdout)
        logs = self.logs(a)
        self.assertEqual(len(logs), 1, logs)
        # a janela e a da marca (um instante, nao "5m"): os 440 de antes do restart nao contam de novo
        self.assertRegex(logs[0], r"--since 20\d\d-\d\d-\d\dT\d\d:\d\d:\d\dZ")
        self.assertNotIn("--since 5m", logs[0])

    def test_marca_velha_usa_a_janela_de_5_min(self):
        a = self.preparar()
        a.marca.write_text(str(int(time.time()) - 2000), encoding="utf-8")
        self.rodar(a, FAKE_440="60")
        self.assertIn("--since 5m", self.logs(a)[0])
        self.assertEqual(len(self.reinicios(a)), 1)

    def test_sem_marca_usa_5_min(self):
        a = self.preparar()
        self.rodar(a, FAKE_440="10")
        self.assertIn("--since 5m", self.logs(a)[0])

    def test_marca_no_futuro_nao_muda_a_janela(self):
        a = self.preparar()
        a.marca.write_text(str(int(time.time()) + 100000), encoding="utf-8")
        self.rodar(a, FAKE_440="60")
        self.assertIn("--since 5m", self.logs(a)[0])

    def test_cinco_rodadas_seguidas_no_mesmo_conflito_reiniciam_uma_vez(self):
        a = self.preparar()
        for _ in range(5):
            self.rodar(a, FAKE_440="60")
        self.assertEqual(len(self.reinicios(a)), 1)


if __name__ == "__main__":
    unittest.main()
