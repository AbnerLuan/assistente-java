package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.JsonNode;

/**
 * CA06.11 e D4/D5: {@code HistoricoMigrado} ({@code limites_da_migracao}, {@code foi_migrada}, {@code ultimo_id_migrado}) e
 * a exibição dos blocos JSON do histórico antigo na rota de mensagens. Só a conversa de {@code MEU_NUMERO} no número
 * principal, e só até o último id migrado e até a hora da migração, lê blocos; {@code meta} ilegível, com fuso ou no
 * futuro dá "nada migrado"; sem {@code historico_migrado}, a contagem é 0. Portado de test_volta8_qa3.py,
 * test_volta8_qa4.py, test_volta8_qa5.py e test_spec01_migracoes.py (foi_migrada), com o estado semeado no banco.
 *
 * <p>
 * Interface esperada: {@code HistoricoMigrado#limitesDaMigracao()} (null se nada é migrado),
 * {@code #ultimoIdMigrado()} e {@code #foiMigrada(long mensagemId, long conversaId, String criadoEm, Limites)}.
 */
class HistoricoMigradoTest extends BaseDeConversas {

	private static final String MIGRACAO = "migracao_v1";
	private static final String ULTIMO = "migracao_v1_ultimo_id";
	private static final String HORA = "2026-09-01T10:00:00";

	@Autowired
	private HistoricoMigrado historico;

	private long meu;

	@BeforeEach
	void conversaPadrao() {
		meu = novaConversa(n1, MEU_JID, 1);
	}

	private List<Long> semear(int n, String criadoEm, long conversa) {
		// sempre "assistant": a fala do usuário lê blocos em qualquer conversa (CA06.10), só a resposta depende da migração
		var ids = new ArrayList<Long>();
		for (int i = 0; i < n; i++) {
			ids.add(mensagem(conversa, "assistant", BLOCOS_IMAGEM, criadoEm));
		}
		return ids;
	}

	private boolean migrada(long id) {
		var linha = linhaDe("SELECT id, conversa_id, criado_em FROM mensagem WHERE id = ?", id);
		return historico.foiMigrada(id, (Long) linha.get("conversa_id"), (String) linha.get("criado_em"),
				historico.limitesDaMigracao());
	}

	private JsonNode mensagens(long conversa) {
		return ok(leitura(url(conversa, "/mensagens"))).get("mensagens");
	}

	private JsonNode daMensagem(long conversa, long id) {
		for (JsonNode m : mensagens(conversa)) {
			if (m.get("id").asLong() == id) {
				return m;
			}
		}
		throw new AssertionError("mensagem " + id + " não veio");
	}

	// --- banco novo e a meta ---

	@Test
	void ca06_11_banco_novo_sem_meta_nada_e_migrado() {
		long m = mensagem(meu, "assistant", BLOCOS_IMAGEM, null);
		assertThat(historico.ultimoIdMigrado()).isZero();
		assertThat(historico.limitesDaMigracao()).isNull();
		assertThat(historico.foiMigrada(m, meu, null, null)).isFalse();
		// port: test_banco_novo_nada_migrado
	}

	@Test
	void ca06_11_com_a_meta_e_o_ultimo_id_registrado_os_limites_saem_com_a_hora_lida() {
		var ids = semear(3, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(ids.getLast()));
		var limites = historico.limitesDaMigracao();
		assertThat(limites).isNotNull();
		assertThat(limites.ultimoId()).isEqualTo(ids.getLast());
		assertThat(limites.instante()).isEqualTo(LocalDateTime.of(2026, 9, 1, 10, 0, 0));
	}

	static Stream<Arguments> horasInvalidas() {
		var horas = new String[] { "2026-09-01T10:00:00+00:00", "2026-09-01T10:00:00Z", "2026-09-01T13:00:00-03:00",
				"2999-01-01T00:00:00", "", "nan", "2026-02-30T10:00:00", "ontem", "2026-09-01T25:00:00" };
		var args = new ArrayList<Arguments>();
		for (String hora : horas) {
			args.add(Arguments.of(hora, true));
			args.add(Arguments.of(hora, false));
		}
		return args.stream();
	}

	@ParameterizedTest(name = "meta [{0}] ultimo registrado={1}")
	@MethodSource("horasInvalidas")
	void ca06_11_meta_com_hora_ilegivel_com_fuso_ou_no_futuro_da_nada_migrado(String hora, boolean registrar) {
		var ids = semear(2, null, meu);
		meta(MIGRACAO, hora);
		if (registrar) {
			meta(ULTIMO, String.valueOf(ids.getLast()));
		}
		assertThat(historico.ultimoIdMigrado()).isZero();
		assertThat(historico.limitesDaMigracao()).isNull();
		ids.forEach(id -> assertThat(migrada(id)).isFalse());
		// ... e a rota mostra os blocos como texto cru
		for (long id : ids) {
			assertThat(daMensagem(meu, id).get("texto").asString()).isEqualTo(BLOCOS_IMAGEM);
		}
		// port: test_meta_com_fuso_futura_ou_ilegivel_nada_migrado
	}

	@Test
	void ca06_11_meta_nula_no_banco_da_nada_migrado() {
		var ids = semear(1, null, meu);
		sql("INSERT INTO meta (chave, valor) VALUES (?, NULL)", MIGRACAO);
		meta(ULTIMO, String.valueOf(ids.getLast()));
		assertThat(historico.limitesDaMigracao()).isNull();
	}

	@Test
	void ca06_11_a_hora_da_migracao_igual_a_agora_vale_e_um_segundo_depois_e_futuro() {
		var ids = semear(1, null, meu);
		meta(ULTIMO, String.valueOf(ids.getLast()));
		meta(MIGRACAO, agoraLocal());
		assertThat(historico.limitesDaMigracao()).isNotNull();
		meta(MIGRACAO, LocalDateTime.now(relogio).plusSeconds(1).withNano(0).toString());
		assertThat(historico.limitesDaMigracao()).isNull();
	}

	@Test
	void ca06_11_meta_so_com_a_data_e_aceita_como_meia_noite() {
		var ids = semear(1, null, meu);
		meta(MIGRACAO, "2026-09-01");
		meta(ULTIMO, String.valueOf(ids.getLast()));
		assertThat(historico.limitesDaMigracao().instante()).isEqualTo(LocalDateTime.of(2026, 9, 1, 0, 0, 0));
		// port: test_meta_so_com_data_e_aceita_como_meia_noite
	}

	@Test
	void ca06_11_hora_com_espaco_no_lugar_do_t_e_com_fracao_de_segundo_tambem_e_aceita_como_no_fromisoformat() {
		var ids = semear(1, null, meu);
		meta(ULTIMO, String.valueOf(ids.getLast()));
		meta(MIGRACAO, "2026-09-01 10:00:00");
		assertThat(historico.limitesDaMigracao().instante()).isEqualTo(LocalDateTime.of(2026, 9, 1, 10, 0, 0));
		meta(MIGRACAO, "2026-09-01T10:00:00.250000");
		assertThat(historico.limitesDaMigracao().instante()).isEqualTo(LocalDateTime.of(2026, 9, 1, 10, 0, 0, 250_000_000));
	}

	@ParameterizedTest(name = "ultimo id [{0}]")
	@ValueSource(strings = { "abc", "", "1.5", "-3", "0" })
	void ca06_11_ultimo_id_ilegivel_negativo_ou_zero_da_nada_migrado(String valor) {
		semear(2, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, valor);
		assertThat(historico.ultimoIdMigrado()).isZero();
		assertThat(historico.limitesDaMigracao()).isNull();
	}

	@Test
	void ca06_11_ultimo_id_com_espacos_em_volta_e_lido_como_inteiro() {
		var ids = semear(2, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, " " + ids.getLast() + " ");
		assertThat(historico.ultimoIdMigrado()).isEqualTo(ids.getLast());
	}

	// --- os três critérios de foi_migrada ---

	@Test
	void ca06_11_blocos_gravados_pelo_json_dumps_viram_o_texto_dos_blocos_com_tipo_imagem() {
		var ids = semear(2, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(ids.getLast()));
		for (long id : ids) {
			var m = daMensagem(meu, id);
			assertThat(m.get("tipo").asString()).isEqualTo("imagem");
			assertThat(m.get("texto").asString()).isEqualTo("foto");
			assertThat(m.get("conteudo").asString()).isEqualTo(BLOCOS_IMAGEM);
		}
	}

	@Test
	void ca06_11_outro_espacamento_aninhado_ou_resposta_gravada_depois_continua_texto_cru() {
		var ids = semear(1, null, meu);
		String compacto = "[{\"type\":\"text\",\"text\":\"a\"}]";
		long sem = mensagem(meu, "assistant", compacto, null);
		// as ids de quem vem antes do último migrado
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(sem));
		assertThat(daMensagem(meu, ids.getFirst()).get("texto").asString()).isEqualTo("foto");
		assertThat(daMensagem(meu, sem).get("texto").asString()).as("sem os espaços do json.dumps").isEqualTo(compacto);
		String aninhado = "[{\"type\": \"text\", \"text\": \"a\", \"n\": 1e2}]";
		long agoraMesmo = mensagem(meu, "assistant", aninhado, null);
		meta(ULTIMO, String.valueOf(agoraMesmo));
		assertThat(daMensagem(meu, agoraMesmo).get("texto").asString()).isEqualTo(aninhado);
		// resposta gravada depois da migração: id acima do último migrado
		long depois = mensagem(meu, "assistant", BLOCOS_IMAGEM, "2026-09-01T09:00:00");
		assertThat(depois).isGreaterThan(agoraMesmo);
		var m = daMensagem(meu, depois);
		assertThat(m.get("tipo").asString()).isEqualTo("texto");
		assertThat(m.get("texto").asString()).isEqualTo(BLOCOS_IMAGEM);
	}

	@Test
	void ca06_11_mensagem_gravada_depois_da_hora_da_migracao_nao_e_migrada_mesmo_com_id_baixo() {
		long antes = mensagem(meu, "assistant", BLOCOS_IMAGEM, "2026-09-01T09:59:59");
		long igual = mensagem(meu, "assistant", BLOCOS_IMAGEM, HORA);
		long depois = mensagem(meu, "assistant", BLOCOS_IMAGEM, "2026-09-01T10:00:01");
		long ultima = mensagem(meu, "assistant", "x", null);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(ultima));
		assertThat(migrada(antes)).isTrue();
		assertThat(migrada(igual)).as("até a hora da migração, inclusive").isTrue();
		assertThat(migrada(depois)).isFalse();
		assertThat(daMensagem(meu, depois).get("texto").asString()).isEqualTo(BLOCOS_IMAGEM);
	}

	@Test
	void ca06_11_mensagem_com_fuso_ou_hora_ilegivel_nao_e_migrada_e_sem_hora_e() {
		var ids = semear(3, null, meu);
		sql("UPDATE mensagem SET criado_em = '2026-09-01T09:00:00+00:00' WHERE id = ?", ids.get(0));
		sql("UPDATE mensagem SET criado_em = 'lixo' WHERE id = ?", ids.get(1));
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(ids.getLast()));
		assertThat(migrada(ids.get(0))).isFalse();
		assertThat(migrada(ids.get(1))).isFalse();
		assertThat(migrada(ids.get(2))).isTrue();
		// port: test_mensagem_com_fuso_ou_ilegivel_nao_e_migrada
	}

	@Test
	void ca06_11_id_acima_do_ultimo_migrado_nao_e_migrado() {
		var ids = semear(4, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(ids.get(1)));
		assertThat(migrada(ids.get(0))).isTrue();
		assertThat(migrada(ids.get(1))).isTrue();
		assertThat(migrada(ids.get(2))).isFalse();
		assertThat(migrada(ids.get(3))).isFalse();
	}

	@Test
	void ca06_11_outra_conversa_com_id_menor_e_criado_em_nulo_nunca_e_migrada() {
		long outra = novaConversa(JID_A);
		var deOutra = semear(2, null, outra);
		var meus = semear(3, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(meus.getLast()));
		deOutra.forEach(id -> assertThat(migrada(id)).isFalse());
		meus.forEach(id -> assertThat(migrada(id)).isTrue());
		deOutra.forEach(id -> assertThat(daMensagem(outra, id).get("texto").asString()).isEqualTo(BLOCOS_IMAGEM));
		// port: test_outra_conversa_com_id_menor_e_criado_nulo_nunca_migrada
	}

	@Test
	void ca06_11_o_mesmo_jid_em_outro_numero_nao_e_a_conversa_padrao() {
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		long outroNumero = novaConversa(n2, MEU_JID, 1);
		var ids = semear(2, null, outroNumero);
		semear(1, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(ids.getLast() + 10));
		ids.forEach(id -> assertThat(migrada(id)).isFalse());
		// foi_migrada compara pela conversa de MEU_JID no principal
	}

	@Test
	void ca06_11_conversa_padrao_so_vale_no_numero_principal() {
		sql("UPDATE numero SET principal = 0 WHERE id = ?", n1);
		long n2 = numero("novo-principal", "Novo", 1, 1, "desconhecido");
		var ids = semear(2, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(ids.getLast()));
		ids.forEach(id -> assertThat(migrada(id)).as("a conversa de MEU_JID agora está num número não principal").isFalse());
		assertThat(n2).isNotEqualTo(n1);
	}

	// --- sem ultimo id registrado: o fallback do Python ---

	@Test
	void ca06_11_sem_historico_migrado_e_sem_o_ultimo_id_a_contagem_e_zero_e_nada_e_migrado() {
		semear(2, "2026-09-01T09:00:00", meu);
		meta(MIGRACAO, HORA);
		assertThat(historico.ultimoIdMigrado()).isZero();
		assertThat(historico.limitesDaMigracao()).isNull();
		var m = mensagens(meu);
		m.forEach(x -> assertThat(x.get("texto").asString()).isEqualTo(BLOCOS_IMAGEM));
		// port: test_fallback_sem_historico_migrado_nao_conta_mensagens_novas_anteriores
	}

	@Test
	void ca06_11_com_historico_migrado_e_sem_o_ultimo_id_conta_as_primeiras_n_mensagens_ate_a_primeira_posterior() {
		var ids = semear(3, "2026-09-01T09:00:00", meu);
		sql("UPDATE mensagem SET criado_em = '2026-09-02T09:00:00' WHERE id = ?", ids.get(2));
		historicoMigrado(MEU_NUMERO, "[{\"role\": \"user\", \"content\": \"a\"}, {\"role\": \"assistant\", \"content\": \"b\"}, "
				+ "{\"role\": \"user\", \"content\": \"c\"}]");
		meta(MIGRACAO, HORA);
		assertThat(historico.ultimoIdMigrado()).isEqualTo(ids.get(1));
		assertThat(migrada(ids.get(0))).isTrue();
		assertThat(migrada(ids.get(1))).isTrue();
		assertThat(migrada(ids.get(2))).isFalse();
	}

	@Test
	void ca06_11_o_fallback_nunca_passa_do_tamanho_do_historico_antigo() {
		var ids = semear(4, null, meu);
		historicoMigrado(MEU_NUMERO, "[{\"role\": \"user\", \"content\": \"a\"}, {\"role\": \"assistant\", \"content\": \"b\"}]");
		meta(MIGRACAO, HORA);
		assertThat(historico.ultimoIdMigrado()).isEqualTo(ids.get(1));
	}

	@ParameterizedTest(name = "historico_migrado {0}")
	@ValueSource(strings = { "nao é json", "{\"a\": 1}", "[1, 2]", "[\"x\"]", "[]", "null", "[[[[[[[[[[1]]]]]]]]]]" })
	void ca06_11_historico_migrado_que_nao_e_lista_de_dicts_conta_zero(String mensagensJson) {
		semear(2, null, meu);
		historicoMigrado(MEU_NUMERO, mensagensJson);
		meta(MIGRACAO, HORA);
		assertThat(historico.ultimoIdMigrado()).isZero();
		assertThat(historico.limitesDaMigracao()).isNull();
	}

	@Test
	void ca06_11_historico_migrado_de_outro_remetente_conta_zero() {
		semear(2, null, meu);
		historicoMigrado("5599999999999", "[{\"role\": \"user\", \"content\": \"de outro\"}]");
		meta(MIGRACAO, HORA);
		assertThat(historico.ultimoIdMigrado()).isZero();
	}

	@Test
	void ca06_11_historico_migrado_sem_a_coluna_mensagens_conta_zero_e_nao_derruba_a_pagina() {
		var ids = semear(2, null, meu);
		sql("CREATE TABLE historico_migrado (remetente TEXT PRIMARY KEY, outra TEXT)");
		sql("INSERT INTO historico_migrado VALUES (?, 'x')", MEU_NUMERO);
		meta(MIGRACAO, HORA);
		assertThat(historico.ultimoIdMigrado()).isZero();
		assertThat(daMensagem(meu, ids.getFirst()).get("texto").asString()).isEqualTo(BLOCOS_IMAGEM);
	}

	@Test
	void ca06_11_o_ultimo_id_registrado_vale_mesmo_sem_a_tabela_historico_migrado() {
		var ids = semear(2, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(ids.getLast()));
		assertThat(historico.ultimoIdMigrado()).isEqualTo(ids.getLast());
		assertThat(daMensagem(meu, ids.getFirst()).get("texto").asString()).isEqualTo("foto");
	}

	// --- a rota: só a conversa padrão lê blocos, e a de grupo/individual comum não ---

	@Test
	void ca06_11_a_conversa_de_meu_numero_no_principal_e_a_unica_que_le_blocos_pela_rota() {
		long outra = novaConversa(JID_A);
		var deOutra = semear(1, null, outra);
		var meus = semear(1, null, meu);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(Math.max(deOutra.getLast(), meus.getLast())));
		assertThat(daMensagem(meu, meus.getFirst()).get("texto").asString()).isEqualTo("foto");
		assertThat(daMensagem(outra, deOutra.getFirst()).get("texto").asString()).isEqualTo(BLOCOS_IMAGEM);
	}

	@Test
	void ca06_11_blocos_ruins_nao_derrubam_a_pagina_da_conversa_migrada() {
		meta(MIGRACAO, HORA);
		var conteudos = List.of("[{\"type\":\"text\",\"text\":null}]", "[{\"type\":\"text\"}]", "[{\"type\":1}]",
				"[{\"type\":[\"text\"],\"text\":\"x\"}]", "[{\"type\":{\"a\":1}}]", "[{\"type\":\"image\"}, \"x\"]",
				"[{\"a\":1}]", "[{\"type\":\"text\",\"text\":\"a\"}", "[{\"type\":\"text\",\"text\":\"a\",\"n\":1e999999}]",
				"[{\"type\":\"text\",\"text\":NaN}]", "[{\"type\":\"text\",\"text\":\"\\ud800\"}]",
				"[{\"type\":\"text\",\"text\":" + "[".repeat(100_000) + "]".repeat(100_000) + "}]");
		long ultimo = 0;
		for (String c : conteudos) {
			ultimo = mensagem(meu, "assistant", c, null);
			mensagem(meu, "user", c, null);
		}
		meta(ULTIMO, String.valueOf(ultimo + 100));
		var lista = mensagens(meu);
		assertThat(lista.size()).isEqualTo(Math.min(50, conteudos.size() * 2));
		lista.forEach(m -> {
			assertThat(m.get("texto").isString()).isTrue();
			assertThat(m.get("tipo").asString()).isEqualTo("texto");
		});
		// port: test_api_mensagens_nao_cai_com_blocos_ruins, test_resposta_do_claude_com_json_profundo_nao_derruba_api
	}

	@Test
	void ca06_11_blocos_com_nul_escapado_valem_e_viram_o_caractere() {
		long id = mensagem(meu, "assistant", "[{\"type\": \"text\", \"text\": \"a\\u0000b\"}]", null);
		meta(MIGRACAO, HORA);
		meta(ULTIMO, String.valueOf(id));
		assertThat(daMensagem(meu, id).get("texto").asString()).isEqualTo("a\u0000b");
	}
}
