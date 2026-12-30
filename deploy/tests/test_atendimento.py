"""Spec 19a, CA19.3 (arquivos do Caddy), CA19.4 a CA19.8 e CA19.14: deploy/vps/atendimento.sh com falsos.

Interface exigida: `atendimento.sh ligar [--confirmo-modos] | conferir | abrir | desligar`; le ASSISTENTE_JAVA_PASTA,
DEPLOY_TENTATIVAS, DEPLOY_INTERVALO, ATENDIMENTO_MEMORIA_MIN_MB, ATENDIMENTO_MEMINFO (o /proc/meminfo, para o teste) e
BACKUP_DESTINO; marcador $PASTA/.atendimento (`<estado> <data> <sha>`); estado do Caddy em
$PASTA/deploy/vps/caddy/estado/atendimento.caddy; sai com 0, 1 (recusa/desfeito) ou 2 (o desligar que nao para o container).
"""
import re
import unittest

from falsos import RAIZ, VPS, ler, posix, sem_comentarios
from falsos19 import (CABECALHO_AGE, ENV_ATEND, ENV_PESSOAL_19, ENDERECOS, RECIPIENTE, SEGREDO_JWT_ATEND,
                      SEGREDO_WEBHOOK_ATEND, SERVICO, VOLUME, Ambiente19, TesteAtendimento, marcar)
from falsos18d import ENV_JAVA, SEGREDO_JWT, SEGREDO_WEBHOOK

SCRIPT = VPS / "atendimento.sh"
CADDY = VPS / "caddy"
LINHA_503 = '\trespond "Atendimento em manutenção. Voltamos em breve." 503\n'
IMPORT = "import /etc/caddy/deploy/estado/atendimento*.caddy"
LIVRES = ["evolution", "postgres", "redis", "caddy", "transcritor"]


class CA19_3_ArquivosDoCaddy(unittest.TestCase):
    def test_CA19_3_1_fechado_e_o_respond_503_de_hoje_byte_a_byte(self):
        self.assertEqual((CADDY / "atendimento-fechado.caddy").read_bytes(), LINHA_503.encode("utf-8"))

    def test_CA19_3_2_aberto_e_o_miolo_do_proxy_do_atendimento(self):
        aberto = (CADDY / "atendimento-aberto.caddy").read_bytes().decode("utf-8")
        for pedaco in ("encode zstd gzip", "reverse_proxy atendimento:8000", "@retorno path /gateway/retorno",
                       "max_size 64KB", "respond 404", "@painel path / /admin /admin/* /api/* /saude /cadastro /login /termos/*"):
            self.assertIn(pedaco, aberto)
        # a versao de antes fica guardada: e a copia que ja esta em uso na VPS e continua valendo como "aberto"
        anterior = (CADDY / "atendimento-aberto-anterior.caddy").read_bytes().decode("utf-8")
        self.assertIn("@painel path / /admin /admin/* /api/* /saude /cadastro /login /termos/*\n", anterior)
        self.assertNotIn("/admin/ajuda/videos", anterior)

    def test_CAAJ_4_o_aberto_serve_os_videos_da_ajuda_por_arquivo(self):
        # Spec AJ: so .mp4, da pasta fora do git, e antes do proxy (senao o Java responderia o index do painel)
        aberto = (CADDY / "atendimento-aberto.caddy").read_bytes().decode("utf-8")
        self.assertIn("@videos path /admin/ajuda/videos/*.mp4", aberto)
        self.assertIn("root * /etc/caddy/deploy/videos", aberto)
        self.assertLess(aberto.index("handle @videos"), aberto.index("handle @painel"))
        self.assertIn("deploy/vps/caddy/videos/", ler(CADDY.parents[2] / ".gitignore"))

    def test_CA19_3_3_o_caddyfile_difere_so_no_import_do_bloco(self):
        t = ler(CADDY / "Caddyfile")
        self.assertEqual(t.count(IMPORT), 1)
        # Spec X4: o bloco tambem importa o snippet da pagina de manutencao (handle_errors), que nao e parte do miolo do estado
        t = t.replace("\timport manutencao\n", "")
        com_503 = t.replace("\t" + IMPORT + "\n", LINHA_503)
        bloco = re.search(r"(?ms)^\{\$ATENDIMENTO_ENDERECO[^}]*\}\s*\{\s*\n(.*?)^\}", com_503).group(1)
        self.assertEqual(bloco, LINHA_503)
        self.assertNotIn("reverse_proxy atendimento", t)
        self.assertIn("import /etc/caddy/sites/*.caddy", t)


class CA19_14_Runbook(unittest.TestCase):
    def test_CA19_14_1_readme_tem_a_secao_do_atendimento(self):
        t = ler(VPS / "README.md")
        obrigatorios = ["install -m 600", ".env.atendimento", "atendimento.sh ligar", "atendimento.sh conferir",
                        "atendimento.sh abrir", "atendimento.sh desligar", "DD19.6",
                        "down -v", "volume rm", "caddy/estado", "--confirmo-modos", "BACKUP_AGE_RECIPIENT"]
        self.assertEqual([o for o in obrigatorios if o not in t], [])
        # os quatro subcomandos na ordem da D10
        posicoes = [t.index(f"atendimento.sh {s}") for s in ("ligar", "conferir", "abrir", "desligar")]
        self.assertEqual(posicoes, sorted(posicoes))
        self.assertRegex(t, r"(?i)edit\w* .*caddy/estado.* à mão|caddy/estado.*à mão")
        self.assertRegex(t, r"(?i)\bup\b.* do servi[cç]o.*sem o `?atendimento\.sh|sem o `?atendimento\.sh`?.*\bup\b")


class Base(TesteAtendimento):
    def existe(self):
        self.assertTrue(SCRIPT.exists(), "deploy/vps/atendimento.sh ainda nao existe (spec 19a, D8)")

    def ligar(self, a, *args, **env):
        self.existe()
        return a.atend("ligar", *args, env=env)

    def abrir(self, a, **env):
        self.existe()
        return a.atend("abrir", env=env)

    def desligar(self, a, **env):
        self.existe()
        return a.atend("desligar", env=env)

    def conferir(self, a, **env):
        self.existe()
        return a.atend("conferir", env=env)

    def nunca_o_proibido(self, a):
        log = "\n".join(a.chamadas())
        self.assertNotRegex(log, r"compose[^\n]*\bdown\b")
        self.assertNotIn("--remove-orphans", log)
        self.assertNotIn("volume rm", log)
        self.assertNotIn("prune", log)
        for sub, linha in a.comandos_docker():
            if sub in ("compose up", "compose stop", "compose restart", "compose rm", "compose run"):
                self.assertIn(SERVICO, linha, linha)
                for outro in LIVRES:
                    self.assertNotRegex(linha, rf"\b{outro}\b", linha)
                self.assertNotRegex(linha, r"assistente-java(?!-atendimento)\s*$", linha)
            if sub == "compose exec" and re.search(r"\bcaddy\b", linha):
                self.assertRegex(linha, r"\bcaddy (validate|reload|wget)\b", linha)
        self.assertNotIn(a.py + "/", log)


class CA19_4_LigarRecusas(Base):
    def recusa(self, a, r, motivo, tinha_marcador=False):
        antes = a.snapshot_envs()
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn(motivo, self.saida(r))
        self.assertNotIn("compose up", " ".join(a.subcomandos()), "recusa vem antes de qualquer up")
        self.assertEqual([l for l in a.chamadas() if l.startswith("age ") and "--version" not in l], [], "sem backup")
        self.assertEqual(a.gravados_em(a.destino), [])
        self.assertEqual((a.pasta / ".atendimento").exists(), tinha_marcador, "a recusa nao cria nem tira o marcador")
        self.assertEqual(a.snapshot_envs(), antes)
        self.sem_segredos(r)
        self.nunca_o_proibido(a)

    def caso(self, motivo, montar=None, env=None, args=(), **kw):
        with self.subTest(motivo=motivo):
            a = self.preparar(**kw)
            if montar:
                montar(a)
            self.recusa(a, self.ligar(a, *args, **(env or {})), motivo, (a.pasta / ".atendimento").exists())

    def test_CA20c_4_sem_o_trocado_nao_recusa_por_causa_da_troca(self):
        a = self.preparar()
        self.assertFalse((a.pasta / ".trocado").exists())
        r = self.ligar(a)
        self.assertNotIn("trocado", self.saida(r))
        self.assertNotIn("Python", self.saida(r))
        self.assertEqual(r.returncode, 0, self.saida(r))

    def test_CA19_4_2_com_o_atendimento_presente(self):
        self.caso(".atendimento", lambda a: a.marcador("ligado"))

    def test_CA19_4_3_env_atendimento_ausente_ou_modo_644(self):
        self.caso(".env.atendimento", env_atend=None)
        self.caso("modo 644", modo_atend=0o644)

    def test_CA19_4_4_webhook_secret_curto_ou_igual_ao_do_pessoal(self):
        self.caso("WEBHOOK_SECRET: curto", env_atend=ENV_ATEND.replace(SEGREDO_WEBHOOK_ATEND, "w" * 31))
        self.caso("WEBHOOK_SECRET: igual ao do PESSOAL", env_atend=ENV_ATEND.replace(SEGREDO_WEBHOOK_ATEND, SEGREDO_WEBHOOK))

    def test_CA19_4_5_jwt_secret_igual_ao_do_pessoal(self):
        self.caso("JWT_SECRET: igual ao do PESSOAL", env_atend=ENV_ATEND.replace(SEGREDO_JWT_ATEND, SEGREDO_JWT))

    def test_CA19_4_6_admin_password_ou_evolution_key_ausentes(self):
        self.caso("ADMIN_PASSWORD: ausente", env_atend="\n".join(
            l for l in ENV_ATEND.splitlines() if not l.startswith("ADMIN_PASSWORD")) + "\n")
        self.caso("EVOLUTION_KEY: ausente", env_atend="\n".join(
            l for l in ENV_ATEND.splitlines() if not l.startswith("EVOLUTION_KEY")) + "\n")

    def test_CA19_4_7_variaveis_da_central_ou_do_principal(self):
        for var in ("CENTRAL_URL", "CENTRAL_TOKEN", "MEU_NUMERO", "EVOLUTION_INSTANCE", "BOT_LID"):
            self.caso(var, env_atend=ENV_ATEND + f"{var}=valor-sintetico-qualquer\n")

    def test_CA19_4_8_sem_a_chave_do_age_ou_sem_o_age(self):
        def sem_chave(a):
            a.escrever_env(ENV_JAVA)
        self.caso("BACKUP_AGE_RECIPIENT", sem_chave)
        self.caso("age", env={"FAKE_SEM_AGE": "1"})

    def test_CA19_4_9_volume_ausente_ou_em_uso(self):
        self.caso("volume", env={"FAKE_VOLUME_AUSENTE": VOLUME})
        self.caso("em uso", env={"FAKE_VOLUME_EM_USO": "1"})

    def test_CA19_4_10_schema_16_ou_18(self):
        for v in (16, 18):
            self.caso("schema", lambda a, v=v: a.criar_banco(schema=v))

    def test_CA19_4_11_pouca_memoria(self):
        self.caso("memória", lambda a: a.escrever_meminfo(700 * 1024))

    def test_CA19_4_12_compose_invalido(self):
        self.caso("compose", env={"FAKE_COMPOSE_CONFIG_FALHA": "1"})

    def test_CA19_4_13_modo_com_ia_exige_confirmo_modos(self):
        self.caso("--confirmo-modos", lambda a: a.criar_banco(numeros=[("atend-a", "ia_primeiro"), ("atend-b", "sombra")]))

    def test_CA19_4_14_caddy_que_nao_esta_no_fechado(self):
        # um aberto esquecido exporia o servico antes do abrir
        self.caso("Caddy", lambda a: a.abrir_caddy())

    def test_CA19_4_15_todos_os_motivos_aparecem_de_uma_vez(self):
        a = self.preparar(env_atend=ENV_ATEND.replace(SEGREDO_JWT_ATEND, SEGREDO_JWT))
        r = self.ligar(a)
        self.assertEqual(r.returncode, 1)
        self.assertIn("JWT_SECRET", self.saida(r))

    def test_CA19_4_16_limite_de_memoria_configuravel(self):
        a = self.preparar()
        a.escrever_meminfo(700 * 1024)
        r = self.ligar(a, ATENDIMENTO_MEMORIA_MIN_MB="600")
        self.assertEqual(r.returncode, 0, self.saida(r))


class CA19_5_LigarFelizEDesfeito(Base):
    def test_CA19_5_1_caminho_feliz_na_ordem(self):
        a = self.preparar()
        r = self.ligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.sem_segredos(r)
        log = a.chamadas()

        def primeiro(padrao, depois=0):
            return next(i for i, l in enumerate(log) if i >= depois and re.search(padrao, l))
        i_img = primeiro(r"docker image inspect")
        i_schema = primeiro(r"docker run .*sqlite3")
        i_backup = primeiro(r"^age -r ")
        i_up = primeiro(r"compose .*up -d --no-deps " + SERVICO)
        i_web = primeiro(r"/webhook/find/atend-a")
        self.assertLess(i_img, i_schema)
        self.assertLess(i_schema, i_backup)
        self.assertLess(i_backup, i_up)
        self.assertLess(i_up, i_web)
        up = log[i_up]
        self.assertIn("--profile atendimento-java", up)
        self.assertEqual(a.estado_do_marcador(), "ligado")
        self.assertEqual(a.caddy_atual(), "fechado")
        # o conteudo aberto nunca vai para o destino: so o .age, com o cabecalho do age
        arquivos = a.gravados_em(a.destino)
        self.assertEqual(len(arquivos), 1, arquivos)
        self.assertRegex(arquivos[0], r"^atendimento-pre-ligar-\d{8}-\d{6}\.tar\.gz\.age$")
        self.assertTrue((a.destino / arquivos[0]).read_bytes().startswith(CABECALHO_AGE.encode()))
        self.assertIn(f"age -r {RECIPIENTE}", "\n".join(log))
        self.nunca_o_proibido(a)

    def test_CA19_5_1b_o_backup_frio_leva_o_wal_e_o_shm_crus(self):
        a = self.preparar()
        for nome, conteudo in (("memoria.db-wal", b"WAL-SINTETICO"), ("memoria.db-shm", b"SHM-SINTETICO")):
            (a.dados / nome).write_bytes(conteudo)
        self.assertEqual(self.ligar(a).returncode, 0)
        arq = next(a.destino.glob("atendimento-pre-ligar-*.tar.gz.age"))
        aberto = a.tmp / "frio.tar.gz"
        aberto.write_bytes(arq.read_bytes().split(b"\n", 1)[1])
        import tarfile
        with tarfile.open(aberto) as t:
            nomes = t.getnames()
            self.assertIn("./memoria.db", nomes)
            self.assertIn("./memoria.db-wal", nomes)
            self.assertIn("./memoria.db-shm", nomes)
            self.assertEqual(t.extractfile("./memoria.db-wal").read(), b"WAL-SINTETICO")

    def test_CA19_5_2_o_container_descartavel_nao_tem_rede_e_le_o_volume_somente_leitura(self):
        a = self.preparar()
        self.assertEqual(self.ligar(a).returncode, 0)
        runs = [l for l in a.chamadas("docker") if " docker run " in l]
        self.assertTrue(runs)
        for l in runs:
            self.assertIn("--network none", l)
            self.assertIn(f"{VOLUME}:/dados:ro", l)
            self.assertIn("--rm", l)
        self.assertTrue(any("immutable=1" in l for l in runs))

    def test_CA19_5_3_imprime_a_contagem_por_modo_sem_telefone_nem_nome(self):
        a = self.preparar()
        r = self.ligar(a)
        self.assertRegex(r.stdout, r"sombra\D+1")
        self.assertRegex(r.stdout, r"desligado\D+1")
        self.assertNotIn("atend-a", r.stdout.split("modos")[-1] if "modos" in r.stdout else "")

    def test_CA19_5_4_com_modo_com_ia_e_confirmo_modos_liga(self):
        a = self.preparar()
        a.criar_banco(numeros=[("atend-a", "ia_primeiro")])
        r = self.ligar(a, "--confirmo-modos")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertRegex(r.stdout, r"ia_primeiro\D+1")

    def desfeito(self, a, r):
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("ligar desfeito", self.saida(r))
        self.assertFalse((a.pasta / ".atendimento").exists())
        subs = [(s, l) for s, l in a.comandos_docker() if s in ("compose stop", "compose rm")]
        self.assertEqual([s for s, _ in subs], ["compose stop", "compose rm"])
        for _, l in subs:
            self.assertTrue(l.rstrip().endswith(SERVICO), l)
        self.assertTrue(any("logs" in l and "--tail 80" in l for l in a.chamadas("docker")))
        self.assertEqual(a.caddy_atual(), "fechado")
        self.sem_segredos(r)
        self.nunca_o_proibido(a)

    def test_CA19_5_5_servico_que_nunca_fica_healthy(self):
        a = self.preparar()
        self.desfeito(a, self.ligar(a, FAKE_ATEND_SAUDE="unhealthy"))

    def test_CA19_5_6_webhook_fora_da_url(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_WEBHOOK_POR="atend-b=http://assistente:8000/webhook/outro/TOKEN-QUALQUER")
        self.desfeito(a, r)
        self.assertNotIn("TOKEN-QUALQUER", self.saida(r))

    def test_CA19_5_7_up_que_falha(self):
        a = self.preparar()
        self.desfeito(a, self.ligar(a, FAKE_UP_FALHA_ATEND="1"))

    def test_CA19_5_8_age_que_falha_no_meio_nao_deixa_parcial_e_nao_sobe(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_AGE_FALHA="1")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertEqual(a.gravados_em(a.destino), [])
        self.assertNotIn("compose up", " ".join(a.subcomandos()))
        self.assertFalse((a.pasta / ".atendimento").exists())

    def test_CA19_5_9_env_com_crlf_e_aspas_passa_sem_mostrar_valores(self):
        crlf = "".join(
            f'{k}="{v}"\r\n' for k, v in (l.split("=", 1) for l in ENV_ATEND.splitlines()))
        a = self.preparar(env_atend=crlf)
        r = self.ligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.sem_segredos(r)

    def test_CA19_5_10_trava_ocupada_nao_roda_nada(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_FLOCK_OCUPADO="1")
        self.assertEqual(r.returncode, 1)
        self.assertEqual(a.chamadas("docker"), [])

    def test_CA19_5_11_sem_atend_na_evolution_liga_e_avisa(self):
        a = self.preparar()
        a.criar_banco(numeros=[])
        r = self.ligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertFalse([l for l in a.chamadas("curl") if "/webhook/find/" in l])


class CAF1d_2_RecusaSoDoImpossivel(Base):
    """Spec F1d, D2 (no lugar da recusa geral da F1c): o unico estado impossivel e a imagem do SQLite com o ATENDIMENTO ja no PostgreSQL
    (.banco-pg). Ligar, conferir e abrir recusam com mensagem clara, sem tocar em nada; o desligar segue valendo. O modo pg esta em
    test_atendimento_pg.py."""

    def no_pg(self, a):
        (a.pasta / ".banco-pg").write_text("atendimento 2026-11-25T10:00:00 abc pre-pg-x.db\n", encoding="utf-8", newline="\n")

    def recusado(self, a, r):
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("PostgreSQL", self.saida(r))
        self.assertIn("RECUSADO", self.saida(r))
        subs = a.subcomandos()
        for proibido in ("compose up", "compose stop", "compose run"):
            self.assertNotIn(proibido, subs)
        self.assertEqual([l for l in a.chamadas() if l.startswith("age ") and "--version" not in l], [], "sem backup")

    def test_CAF1d_2_1_ligar_com_a_imagem_do_sqlite_e_o_atendimento_no_postgres_recusa(self):
        a = self.preparar()
        self.no_pg(a)
        self.recusado(a, self.ligar(a))
        self.assertIsNone(a.estado_do_marcador())
        self.assertEqual(a.gravados_em(a.destino), [])

    def test_CAF1d_2_2_conferir_e_abrir_com_a_imagem_do_sqlite_e_o_atendimento_no_postgres_recusam(self):
        a = self.preparar()
        a.marcador("ligado")
        self.no_pg(a)
        self.recusado(a, self.conferir(a))
        r = self.abrir(a)
        self.recusado(a, r)
        self.assertNotIn("compose exec", a.subcomandos())
        self.assertEqual(a.estado_do_marcador(), "ligado")

    def test_CAF1d_2_3_so_o_pessoal_no_postgres_com_imagem_do_sqlite_nao_recusa_por_isso(self):
        a = self.preparar()
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n", encoding="utf-8", newline="\n")
        self.assertNotIn("PostgreSQL", self.saida(self.conferir(a)))

    def test_CAF1d_2_4_desligar_segue_valendo_com_o_atendimento_no_postgres(self):
        a = self.preparar()
        a.marcador("ligado")
        self.no_pg(a)
        r = self.desligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertIsNone(a.estado_do_marcador())


class CA19_6_AbrirEDesligar(Base):
    def test_CA19_6_1_abrir_troca_valida_recarrega_e_grava(self):
        a = self.preparar()
        a.marcador("ligado")
        r = self.abrir(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.caddy_atual(), "aberto")
        self.assertEqual(a.estado_do_marcador(), "aberto")
        subs = a.subcomandos()
        log = "\n".join(l for _, l in a.comandos_docker())
        self.assertLess(log.index("caddy validate"), log.index("caddy reload"))
        self.assertNotIn("compose restart", subs)
        self.assertNotIn("compose up", subs)
        curls = "\n".join(a.chamadas("curl"))
        for host in ("atend1.example.com", "atend2.example.com"):
            self.assertIn(host, curls)
        self.assertIn("/gateway/retorno", curls)
        self.sem_segredos(r)
        self.nunca_o_proibido(a)

    def test_CA19_6_2_validate_reprovado_volta_o_fechado_sem_reload(self):
        a = self.preparar()
        a.marcador("ligado")
        r = self.abrir(a, FAKE_VALIDATE_FALHA="1")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertEqual(a.caddy_atual(), "fechado")
        self.assertEqual(a.estado_do_marcador(), "ligado")
        self.assertFalse([l for _, l in a.comandos_docker() if "caddy reload" in l])
        self.assertEqual([p.name for p in a.estado_caddy.parent.iterdir()], ["atendimento.caddy"])

    def test_CA19_6_3_reload_que_falha_depois_do_validate_volta_arquivo_e_config(self):
        a = self.preparar()
        a.marcador("ligado")
        r = self.abrir(a, FAKE_RELOAD_FALHA="primeiro")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertEqual(a.caddy_atual(), "fechado")
        self.assertEqual(a.estado_do_marcador(), "ligado")
        reloads = [l for _, l in a.comandos_docker() if "caddy reload" in l]
        self.assertEqual(len(reloads), 2, "o segundo reload devolve a config do fechado")

    def test_CA19_6_4_dominio_que_nao_responde_200_ou_da_502_no_retorno_desfaz(self):
        for env in ({"FAKE_ATEND_CODIGO": "502"}, {"FAKE_RETORNO_CODIGO": "502"}):
            with self.subTest(env=env):
                a = self.preparar()
                a.marcador("ligado")
                r = self.abrir(a, **env)
                self.assertEqual(r.returncode, 1, self.saida(r))
                self.assertEqual(a.caddy_atual(), "fechado")
                self.assertEqual(a.estado_do_marcador(), "ligado")
                self.assertEqual(len([1 for _, l in a.comandos_docker() if "caddy reload" in l]), 2)

    def test_CAU3_6_abrir_e_conferir_aceitam_a_saude_nova_e_a_raiz_da_imagem_antiga(self):
        # Spec U3, D10: a imagem antiga não tem /saude (404) e responde o ping na raiz; a nova responde /saude e a raiz redireciona (302)
        for env in ({"FAKE_SEM_SAUDE": "1"}, {"FAKE_RAIZ_302": "1"}):
            with self.subTest(env=env):
                a = self.preparar()
                a.marcador("ligado")
                r = self.abrir(a, **env)
                self.assertEqual(r.returncode, 0, self.saida(r))
                self.assertEqual(a.caddy_atual(), "aberto")
                a = self.preparar()
                a.marcador("ligado")
                r = self.conferir(a, **env)
                self.assertEqual(r.returncode, 0, self.saida(r))

    def test_CAU3_6_raiz_302_vale_de_reserva_quando_o_saude_falha(self):
        # imagem sem /saude e a raiz do ATENDIMENTO redirecionando (302): o dominio ainda conta como de pe
        a = self.preparar()
        a.marcador("ligado")
        r = self.abrir(a, FAKE_SEM_SAUDE="1", FAKE_RAIZ_302="1")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.caddy_atual(), "aberto")

    def test_CAAJ_4_o_aberto_novo_tem_os_videos_e_a_copia_antiga_nao(self):
        a = self.preparar()
        a.marcador("aberto")
        a.abrir_caddy_anterior()
        self.assertNotIn("@videos", a.estado_caddy.read_text(encoding="utf-8"))
        a.abrir_caddy()
        novo = a.estado_caddy.read_text(encoding="utf-8")
        self.assertIn("@videos", novo)
        for caminho in ("/saude", "/cadastro", "/login", "/termos/*"):
            self.assertIn(caminho, [l for l in novo.splitlines() if "@painel path" in l][0])

    def test_CAU3_6_caddy_antigo_em_uso_continua_aberto_para_o_conferir(self):
        a = self.preparar()
        a.marcador("aberto")
        a.abrir_caddy_anterior()
        r = self.conferir(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertIn("estado do Caddy: aberto", self.saida(r))

    def test_CAU3_6_reaplicar_caddy_troca_a_copia_antiga_pela_nova_com_validate_e_reload(self):
        a = self.preparar()
        a.marcador("aberto")
        a.abrir_caddy_anterior()
        r = a.atend("reaplicar-caddy")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.caddy_atual(), "aberto")
        cmds = [l for _, l in a.comandos_docker()]
        self.assertTrue([l for l in cmds if "caddy validate" in l])
        self.assertTrue([l for l in cmds if "caddy reload" in l])

    def test_CAU3_6_reaplicar_caddy_nao_mexe_quando_nao_e_a_copia_antiga_do_aberto(self):
        for estado, preparar in (("aberto", "novo"), ("ligado", "fechado"), ("aberto", "fechado")):
            with self.subTest(estado=estado, caddy=preparar):
                a = self.preparar()
                a.marcador(estado)
                if preparar == "novo":
                    a.abrir_caddy()
                antes = a.estado_caddy.read_bytes()
                r = a.atend("reaplicar-caddy")
                self.assertEqual(r.returncode, 0, self.saida(r))
                self.assertEqual(a.estado_caddy.read_bytes(), antes)
                self.assertFalse([l for _, l in a.comandos_docker() if "caddy reload" in l])

    def test_CA19_6_5_abrir_recusa_sem_ligado_ou_ja_aberto(self):
        for estado in (None, "aberto"):
            with self.subTest(estado=estado):
                a = self.preparar()
                if estado:
                    a.marcador(estado)
                r = self.abrir(a)
                self.assertEqual(r.returncode, 1, self.saida(r))
                self.assertFalse([l for _, l in a.comandos_docker() if "caddy" in l and "reload" in l])
                self.assertIn(a.estado_do_marcador(), (None, "aberto"))

    def test_CA19_6_6_abrir_exige_conferir_verde(self):
        a = self.preparar()
        a.marcador("ligado")
        r = self.abrir(a, FAKE_ATEND_SAUDE="unhealthy")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("unhealthy", self.saida(r))
        self.assertNotEqual(a.caddy_atual(), "aberto")
        self.assertFalse([l for _, l in a.comandos_docker() if "caddy reload" in l])

    def test_CA19_6_7_desligar_fecha_o_caddy_antes_do_stop_e_remove_o_marcador(self):
        a = self.preparar()
        a.marcador("aberto")
        a.abrir_caddy()
        r = self.desligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        linhas = [l for _, l in a.comandos_docker()]
        i_reload = max(i for i, l in enumerate(linhas) if "caddy reload" in l)
        i_stop = next(i for i, l in enumerate(linhas) if re.search(r"compose .*stop -t 100 " + SERVICO + r"$", l))
        i_rm = next(i for i, l in enumerate(linhas) if re.search(r"compose .*rm -f " + SERVICO + r"$", l))
        self.assertLess(i_reload, i_stop)
        self.assertLess(i_stop, i_rm)
        self.assertEqual(a.caddy_atual(), "fechado")
        self.assertFalse((a.pasta / ".atendimento").exists())
        self.assertTrue((a.dados / "memoria.db").exists(), "o volume fica")
        self.nunca_o_proibido(a)

    def test_CA19_6_8_container_que_nao_para_da_2(self):
        for env in ({"FAKE_NAO_PARA": "1"}, {"FAKE_STOP_FALHA": "1"}):
            with self.subTest(env=env):
                a = self.preparar()
                a.marcador("aberto")
                a.abrir_caddy()
                r = self.desligar(a, **env)
                self.assertEqual(r.returncode, 2, self.saida(r))
                self.assertEqual(a.caddy_atual(), "fechado")

    def test_CA19_6_9_caddy_que_nao_fecha_nao_para_o_servico(self):
        a = self.preparar()
        a.marcador("aberto")
        a.abrir_caddy()
        r = self.desligar(a, FAKE_VALIDATE_FALHA="1")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertFalse([s for s in a.subcomandos() if s in ("compose stop", "compose rm")])

    def test_CA19_6_10_nunca_o_proibido_em_nenhum_subcomando(self):
        a = self.preparar()
        for args, env in ((("ligar",), {}), (("conferir",), {}), (("abrir",), {}), (("desligar",), {}),
                          (("ligar",), {"FAKE_ATEND_SAUDE": "unhealthy"})):
            a.atend(*args, env=env)
            if args == ("desligar",):
                a.marcador("ligado")
        self.nunca_o_proibido(a)

    def test_CA19_6_11_troca_atomica_no_texto(self):
        fonte = sem_comentarios(ler(SCRIPT))
        self.assertIn("mktemp", fonte)
        self.assertRegex(fonte, r"\bmv\b")
        self.assertNotRegex(fonte, r">\s*\"?\$\{?PASTA\}?/deploy/vps/caddy/estado/atendimento\.caddy")


class CA19_7_Conferir(Base):
    def test_CA19_7_1_tudo_bem_sai_0_e_so_le(self):
        a = self.preparar()
        a.marcador("ligado")
        a.estado_caddy.parent.mkdir(parents=True, exist_ok=True)
        (a.estado_caddy).write_bytes((CADDY / "atendimento-fechado.caddy").read_bytes())
        antes = a.snapshot_envs()
        r = self.conferir(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.snapshot_envs(), antes)
        for sub in a.subcomandos():
            self.assertIn(sub, {"inspect", "image inspect", "compose ps", "compose exec"}, sub)
        for l in a.chamadas("curl"):
            self.assertIn("127.0.0.1:8080", l)
        self.assertRegex(self.saida(r), r"sombra\D+1")
        self.assertIn("atendimento_pedido", self.saida(r))  # o contar.sh do banco do atendimento
        self.assertRegex(self.saida(r), r"(?i)caddy\D+fechado")
        self.sem_segredos(r)

    def casos(self, motivo, **env):
        with self.subTest(motivo=motivo):
            a = self.preparar()
            a.marcador("ligado")
            if "FAKE_ERROS" in env:
                a.criar_banco(erros=int(env.pop("FAKE_ERROS")))
            r = self.conferir(a, **env)
            self.assertEqual(r.returncode, 1, self.saida(r))
            self.assertIn(motivo, self.saida(r))
            for sub in a.subcomandos():
                self.assertIn(sub, {"inspect", "image inspect", "compose ps", "compose exec"}, sub)

    def test_CA19_7_2_cada_problema_da_1_com_o_seu_motivo(self):
        self.casos("atend-a: close", FAKE_CONEXAO_POR="atend-a=close")
        self.casos("ERROR", FAKE_ERROS="3")
        self.casos("unhealthy", FAKE_ATEND_SAUDE="unhealthy")
        self.casos("webhook", FAKE_WEBHOOK_POR="atend-b=http://assistente:8000/x")
        self.casos("GET /", FAKE_RAIZ_VAZIA="1")

    def test_CA19_7_3_estado_do_caddy_diferente_do_marcador_e_problema(self):
        a = self.preparar()
        a.marcador("aberto")
        a.estado_caddy.parent.mkdir(parents=True, exist_ok=True)
        a.estado_caddy.write_bytes((CADDY / "atendimento-fechado.caddy").read_bytes())
        r = self.conferir(a)
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("Caddy", self.saida(r))


class CA19_8_GarantirEstadoDoCaddy(Base):
    def chamar(self, a, funcao):
        ajuda = a.tmp / "chamar.sh"
        ajuda.write_text('source "$ASSISTENTE_JAVA_PASTA/deploy/vps/comum.sh"\n"$@"\n', encoding="utf-8", newline="\n")
        return a.rodar(ajuda, funcao)

    def test_CA19_8_1_sem_o_arquivo_cria_o_fechado(self):
        a = self.preparar()
        self.assertFalse(a.estado_caddy.exists())
        r = self.chamar(a, "garantir_estado_do_caddy")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.caddy_atual(), "fechado")

    def test_CA19_8_2_com_o_aberto_nao_mexe(self):
        a = self.preparar()
        a.abrir_caddy()
        antes = a.estado_caddy.read_bytes()
        self.assertEqual(self.chamar(a, "garantir_estado_do_caddy").returncode, 0)
        self.assertEqual(a.estado_caddy.read_bytes(), antes)
        self.assertEqual(a.caddy_atual(), "aberto")

    def test_CA19_8_3_caddy_estado_apagado_e_recriado_pelo_proximo_up(self):
        a = self.preparar()
        a.abrir_caddy()
        import shutil
        shutil.rmtree(a.estado_caddy.parent)
        self.assertEqual(self.chamar(a, "garantir_estado_do_caddy").returncode, 0)
        self.assertEqual(a.caddy_atual(), "fechado")

    def test_CA19_8_4_os_tres_scripts_chamam_antes_de_qualquer_up(self):
        for nome in ("atualizar-java.sh", "atendimento.sh"):
            with self.subTest(script=nome):
                fonte = sem_comentarios(ler(VPS / nome))
                i_garantir = fonte.index("garantir_estado_do_caddy")
                ups = [m.start() for m in re.finditer(r"compose(_atend)? [^\n|]*\bup\b", fonte)]
                self.assertTrue(ups, nome)
                self.assertLess(i_garantir, min(ups), nome)

    def test_CA19_8_5_atualizar_java_com_o_caddy_estado_apagado_recria_o_fechado(self):
        from falsos import SHA, Ambiente
        a = Ambiente()
        self.addCleanup(a.limpar)
        a.instalar_scripts()
        (a.pasta / "deploy" / "vps" / "caddy").mkdir(parents=True, exist_ok=True)
        for f in CADDY.glob("atendimento-*.caddy"):
            (a.pasta / "deploy" / "vps" / "caddy" / f.name).write_bytes(f.read_bytes())
        a.imagem("assistente-java:atual", "A")
        a.imagem("assistente-transcritor:atual", "B")
        r = a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", env={"SSH_ORIGINAL_COMMAND": f"deploy {SHA}"})
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual((a.pasta / "deploy" / "vps" / "caddy" / "estado" / "atendimento.caddy").read_bytes(),
                         (CADDY / "atendimento-fechado.caddy").read_bytes())


class Quebras(Base):
    def test_marcador_com_conteudo_invalido_vale_ligado(self):
        a = self.preparar()
        a.marcador("ligado")  # o servico existe e roda; so o conteudo do marcador esta errado
        (a.pasta / ".atendimento").write_text("lixo qualquer\n", encoding="utf-8")
        r = self.abrir(a)  # tratado como `ligado`: o abrir segue
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.estado_do_marcador(), "aberto")

    def test_estrutura_principal_exit(self):
        linhas = [l for l in ler(SCRIPT).splitlines() if l.strip()]
        self.assertRegex(linhas[-1], r'^principal "\$@"; exit$')
        self.assertRegex(ler(SCRIPT), r"(?m)^principal\(\) \{")

    def test_o_script_nunca_tem_o_proibido(self):
        fonte = sem_comentarios(ler(SCRIPT))
        self.assertNotRegex(fonte, r"\bdown\b")
        self.assertNotIn("--remove-orphans", fonte)
        self.assertNotIn("volume rm", fonte)
        self.assertNotIn("prune", fonte)
        self.assertNotRegex(fonte, r"/opt/assistente(?!-java)")
        self.assertNotRegex(fonte, r"\b(crontab|authorized_keys)\b")
        self.assertIn("/tmp/assistente-deploy.lock", ler(VPS / "comum.sh") + fonte)


if __name__ == "__main__":
    unittest.main()
