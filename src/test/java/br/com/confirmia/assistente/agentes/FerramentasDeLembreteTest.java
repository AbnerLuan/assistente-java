package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * CA10.6 (D5, D6, agentes.py:57-80): criar_lembrete, listar_lembretes e cancelar_lembrete presos à conversa da mensagem, com
 * as mensagens de erro do Python (missing/unexpected/multiple values, int(), strptime).
 */
@Timeout(120)
class FerramentasDeLembreteTest extends BaseDoCerebro {

	private static final String FORMATO = "'%Y-%m-%dT%H:%M'";
	private long a;
	private long b;

	@BeforeEach
	void semear() {
		long agente = agenteTres(SONNET);
		a = conversaCom(CLIENTE, agente);
		b = conversaCom(TERCEIRO, agente);
	}

	private Resultado usar(String nome, Map<String, Object> entrada) {
		return new Resultado(resultadoDaFerramenta(SONNET, nome, entrada));
	}

	/** O tool_result: texto e is_error. */
	record Resultado(tools.jackson.databind.JsonNode no) {

		String texto() {
			return no.get("content").asString();
		}

		boolean erro() {
			return no.get("is_error").asBoolean();
		}
	}

	// port: test_ferramenta_criar_lembrete_grava_no_jid_da_conversa
	@Test
	void ca10_6_criar_lembrete_futuro_grava_na_conversa_e_devolve_o_id_e_a_data() {
		var r = usar("criar_lembrete", entrada("quando", futuro(60), "texto", "pão"));
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).isEqualTo("Lembrete 1 criado para 12/10/2026 11:00.");
		var linhas = jdbc.sql("SELECT conversa_id, jid, texto, disparar_em, cancelado, disparado_em FROM lembrete").query()
			.listOfRows();
		assertThat(linhas).hasSize(1);
		assertThat(num(linhas.getFirst().get("conversa_id"))).isEqualTo(a);
		assertThat(linhas.getFirst().get("jid")).isEqualTo(CLIENTE);
		assertThat(linhas.getFirst().get("texto")).isEqualTo("pão");
		assertThat(linhas.getFirst().get("disparar_em")).isEqualTo("2026-10-12T11:00:00");
		assertThat(lembretesPendentes(b)).isEmpty();
	}

	@Test
	void ca10_6_quando_com_um_digito_nos_campos_vale_como_no_strptime_do_python() {
		var r = usar("criar_lembrete", entrada("quando", "2099-1-1T9:5", "texto", "x"));
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).isEqualTo("Lembrete 1 criado para 01/01/2099 09:05.");
		assertThat(jdbc.sql("SELECT disparar_em FROM lembrete").query(String.class).single()).isEqualTo("2099-01-01T09:05:00");
	}

	@Test
	void ca10_6_ano_com_digitos_arabe_indicos_vale_como_o_d_do_python_mas_o_resto_nao() {
		var r = usar("criar_lembrete", entrada("quando", "٢٠٩٩-01-01T09:00", "texto", "x"));
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).isEqualTo("Lembrete 1 criado para 01/01/2099 09:00.");
		assertThat(jdbc.sql("SELECT disparar_em FROM lembrete").query(String.class).single()).isEqualTo("2099-01-01T09:00:00");
	}

	// port: test_ferramenta_criar_lembrete_invalido_vira_erro
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"ontem|time data 'ontem' does not match format " + FORMATO,
			"2099-13-01T09:00|time data '2099-13-01T09:00' does not match format " + FORMATO,
			"2099-01-01 09:00|time data '2099-01-01 09:00' does not match format " + FORMATO,
			"2099-01-01T24:00|time data '2099-01-01T24:00' does not match format " + FORMATO,
			"2099-01-01T09:00:00|unconverted data remains: :00",
			"2099-01-01T09:00Z|unconverted data remains: Z",
			"2099-02-30T09:00|day is out of range for month",
			"2000-01-01T00:00|Esse horário já passou." })
	void ca10_6_quando_invalido_ou_passado_vira_erro_e_nada_e_gravado(String quando, String mensagem) {
		var r = usar("criar_lembrete", entrada("quando", quando, "texto", "x"));
		assertThat(r.erro()).isTrue();
		assertThat(r.texto()).isEqualTo("Erro: " + mensagem);
		assertThat(contar("lembrete", "")).isZero();
	}

	@Test
	void ca10_6_quando_vazio_e_espacos_nao_casam_com_o_formato() {
		var r = usar("criar_lembrete", entrada("quando", "", "texto", "x"));
		assertThat(r.texto()).isEqualTo("Erro: time data '' does not match format " + FORMATO);
	}

	@Test
	void ca10_6_horario_igual_ao_agora_ja_passou_e_um_minuto_depois_vale() {
		var igual = usar("criar_lembrete", entrada("quando", futuro(0), "texto", "x"));
		assertThat(igual.erro()).isTrue();
		assertThat(igual.texto()).isEqualTo("Erro: Esse horário já passou.");
		assertThat(contar("lembrete", "")).isZero();
	}

	@Test
	void ca10_6_quando_que_nao_e_texto_vira_erro_de_ferramenta_sem_gravar() {
		var r = usar("criar_lembrete", entrada("quando", 123, "texto", "x"));
		assertThat(r.erro()).isTrue();
		assertThat(r.texto()).startsWith("Erro: ");
		assertThat(contar("lembrete", "")).isZero();
	}

	@Test
	void ca10_6_sem_quando_diz_que_falta_o_argumento() {
		var r = usar("criar_lembrete", entrada("texto", "x"));
		assertThat(r.erro()).isTrue();
		assertThat(r.texto()).isEqualTo("Erro: criar_lembrete() missing 1 required positional argument: 'quando'");
		assertThat(contar("lembrete", "")).isZero();
	}

	@Test
	void ca10_6_sem_texto_diz_que_falta_o_argumento() {
		var r = usar("criar_lembrete", entrada("quando", futuro(60)));
		assertThat(r.texto()).isEqualTo("Erro: criar_lembrete() missing 1 required positional argument: 'texto'");
	}

	@Test
	void ca10_6_sem_nenhum_argumento_usa_a_forma_plural_do_python() {
		var r = usar("criar_lembrete", entrada());
		assertThat(r.texto()).isEqualTo("Erro: criar_lembrete() missing 2 required positional arguments: 'quando' and 'texto'");
	}

	@Test
	void ca10_6_cancelar_sem_id_e_listar_com_argumento_a_mais() {
		assertThat(usar("cancelar_lembrete", entrada()).texto())
			.isEqualTo("Erro: cancelar_lembrete() missing 1 required positional argument: 'id'");
		assertThat(usar("listar_lembretes", entrada("x", 1)).texto())
			.isEqualTo("Erro: listar_lembretes() got an unexpected keyword argument 'x'");
	}

	@Test
	void ca10_6_com_jid_extra_diz_argumento_inesperado_e_nada_e_gravado_em_outra_conversa() {
		var r = usar("criar_lembrete", entrada("quando", "2999-01-01T00:00", "texto", "x", "jid", TERCEIRO));
		assertThat(r.erro()).isTrue();
		assertThat(r.texto()).isEqualTo("Erro: criar_lembrete() got an unexpected keyword argument 'jid'");
		assertThat(contar("lembrete", "")).isZero();
	}

	@Test
	void ca10_6_conversa_no_input_diz_valores_multiplos_e_nenhum_argumento_escolhe_a_conversa() {
		var conversaDoOutro = new LinkedHashMap<String, Object>();
		conversaDoOutro.put("id", b);
		var r = usar("criar_lembrete", entrada("conversa", conversaDoOutro, "quando", "2999-01-01T00:00", "texto", "x"));
		assertThat(r.erro()).isTrue();
		assertThat(r.texto()).isEqualTo("Erro: criar_lembrete() got multiple values for argument 'conversa'");
		assertThat(contar("lembrete", "")).isZero();
	}

	@Test
	void ca10_6_argumento_a_mais_e_reportado_antes_do_que_falta_e_o_primeiro_a_mais_na_ordem_do_json() {
		assertThat(usar("criar_lembrete", entrada("jid", TERCEIRO)).texto())
			.isEqualTo("Erro: criar_lembrete() got an unexpected keyword argument 'jid'");
		assertThat(usar("cancelar_lembrete", entrada("id", 1, "extra", 2, "outro", 3)).texto())
			.isEqualTo("Erro: cancelar_lembrete() got an unexpected keyword argument 'extra'");
	}

	@ParameterizedTest
	@CsvSource({ "conversa_id", "numero_id", "jid", "conversa", "self" })
	void ca10_6_nenhuma_chave_extra_escolhe_conversa_jid_ou_numero(String chave) {
		var r = usar("listar_lembretes", entrada(chave, b));
		assertThat(r.erro()).isTrue();
		assertThat(r.texto()).startsWith("Erro: listar_lembretes() ");
	}

	@Test
	void ca10_6_listar_mostra_pendentes_em_ordem_de_disparo_e_so_os_da_conversa() {
		semearLembrete(a, "segundo", "2026-10-14T09:30:00");
		semearLembrete(a, "primeiro", "2026-10-13T08:05:00");
		long cancelado = semearLembrete(a, "cancelado", "2026-10-13T07:00:00");
		jdbc.sql("UPDATE lembrete SET cancelado = 1 WHERE id = ?").param(cancelado).update();
		long disparado = semearLembrete(a, "disparado", "2026-10-13T06:00:00");
		jdbc.sql("UPDATE lembrete SET disparado_em = '2026-10-13T06:00:01' WHERE id = ?").param(disparado).update();
		semearLembrete(b, "segredo do outro", "2026-10-13T05:00:00");
		var r = usar("listar_lembretes", entrada());
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).isEqualTo("2: 13/10/2026 08:05 - primeiro\n1: 14/10/2026 09:30 - segundo");
		assertThat(r.texto()).doesNotContain("segredo");
	}

	// port: test_ferramenta_listar_lembretes_nao_vaza
	@Test
	void ca10_6_listar_de_b_nao_mostra_os_de_a() {
		semearLembrete(a, "segredo do Abner", "2026-10-13T09:00:00");
		// a conversa B (TERCEIRO) pede
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "listar_lembretes", entrada()),
				Resposta.texto("ok"));
		falar(TERCEIRO, "meus lembretes");
		var resultado = resultados(claude.pedidos().get(1)).get(0);
		assertThat(resultado.get("content").asString()).isEqualTo("Nenhum lembrete pendente.");
		assertThat(resultado.get("is_error").asBoolean()).isFalse();
	}

	@Test
	void ca10_6_listar_sem_nenhum_diz_nenhum_lembrete_pendente() {
		var r = usar("listar_lembretes", entrada());
		assertThat(r.texto()).isEqualTo("Nenhum lembrete pendente.");
	}

	@Test
	void ca10_6_cancelar_o_proprio_lembrete_devolve_cancelado_e_o_marca() {
		long id = semearLembrete(a, "x", "2026-10-13T09:00:00");
		var r = usar("cancelar_lembrete", entrada("id", id));
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).isEqualTo("Lembrete " + id + " cancelado.");
		assertThat(contar("lembrete", "id = ? AND cancelado = 1", id)).isEqualTo(1);
	}

	// port: test_ferramenta_cancelar_lembrete_de_outro_jid
	@Test
	void ca10_6_cancelar_o_lembrete_de_outra_conversa_da_erro_e_o_lembrete_continua() {
		long idDoA = semearLembrete(a, "remédio do Abner", "2026-10-13T09:00:00");
		claude.roteiro(SONNET,
				Resposta.ferramenta("t1", "cancelar_lembrete", entrada("id", idDoA)),
				Resposta.texto("feito"));
		falar(TERCEIRO, "cancela o lembrete");
		var r = resultados(claude.pedidos().get(1)).get(0);
		assertThat(r.get("is_error").asBoolean()).isTrue();
		assertThat(r.get("content").asString()).isEqualTo("Erro: Não existe lembrete pendente com id " + idDoA + ".");
		assertThat(lembretesPendentes(a)).hasSize(1);
	}

	@Test
	void ca10_6_cancelar_lembrete_ja_disparado_ou_ja_cancelado_da_erro() {
		long disparado = semearLembrete(a, "d", "2026-10-13T09:00:00");
		jdbc.sql("UPDATE lembrete SET disparado_em = '2026-10-13T09:00:01' WHERE id = ?").param(disparado).update();
		assertThat(usar("cancelar_lembrete", entrada("id", disparado)).texto())
			.isEqualTo("Erro: Não existe lembrete pendente com id " + disparado + ".");
	}

	@Test
	void ca10_6_cancelar_duas_vezes_o_segundo_da_erro() {
		long id = semearLembrete(a, "x", "2026-10-13T09:00:00");
		claude.roteiro(SONNET,
				Resposta.blocos("tool_use",
						Resposta.toolUse("t1", "cancelar_lembrete", entrada("id", id)),
						Resposta.toolUse("t2", "cancelar_lembrete", entrada("id", id))),
				Resposta.texto("ok"));
		falar(CLIENTE, "x");
		var rs = resultados(claude.pedidos().get(1));
		assertThat(rs.get(0).get("is_error").asBoolean()).isFalse();
		assertThat(rs.get(1).get("is_error").asBoolean()).isTrue();
		assertThat(rs.get(1).get("content").asString()).isEqualTo("Erro: Não existe lembrete pendente com id " + id + ".");
	}

	@Test
	void ca10_6_id_abc_segue_o_int_do_python() {
		assertThat(usar("cancelar_lembrete", entrada("id", "abc")).texto())
			.isEqualTo("Erro: invalid literal for int() with base 10: 'abc'");
	}

	@Test
	void ca10_6_id_texto_com_ponto_decimal_nao_converte() {
		assertThat(usar("cancelar_lembrete", entrada("id", "3.0")).texto())
			.isEqualTo("Erro: invalid literal for int() with base 10: '3.0'");
	}

	@Test
	void ca10_6_id_1_9_trunca_para_1_e_a_mensagem_leva_o_valor_do_modelo() {
		long id = semearLembrete(a, "x", "2026-10-13T09:00:00");
		assertThat(id).isEqualTo(1);
		var r = usar("cancelar_lembrete", entrada("id", 1.9));
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).isEqualTo("Lembrete 1.9 cancelado.");
		assertThat(contar("lembrete", "id = 1 AND cancelado = 1")).isEqualTo(1);
	}

	@Test
	void ca10_6_id_true_vale_1() {
		long id = semearLembrete(a, "x", "2026-10-13T09:00:00");
		assertThat(id).isEqualTo(1);
		var r = usar("cancelar_lembrete", entrada("id", true));
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).isEqualTo("Lembrete True cancelado.");
	}

	@Test
	void ca10_6_id_null_da_o_erro_do_int_com_nonetype() {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", null);
		assertThat(usar("cancelar_lembrete", m).texto())
			.isEqualTo("Erro: int() argument must be a string, a bytes-like object or a real number, not 'NoneType'");
	}

	@Test
	void ca10_6_id_lista_e_objeto_dao_o_erro_do_int_com_list_e_dict() {
		assertThat(usar("cancelar_lembrete", entrada("id", java.util.List.of(1))).texto())
			.isEqualTo("Erro: int() argument must be a string, a bytes-like object or a real number, not 'list'");
		assertThat(usar("cancelar_lembrete", entrada("id", Map.of("a", 1))).texto())
			.isEqualTo("Erro: int() argument must be a string, a bytes-like object or a real number, not 'dict'");
	}

	@Test
	void ca10_6_id_texto_com_espacos_e_sublinhado_converte_como_no_python() {
		for (int i = 0; i < 10; i++) {
			semearLembrete(a, "l" + i, "2026-10-13T09:0" + i + ":00");
		}
		var r = usar("cancelar_lembrete", entrada("id", " 1_0 "));
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).isEqualTo("Lembrete  1_0  cancelado.");
		assertThat(contar("lembrete", "id = 10 AND cancelado = 1")).isEqualTo(1);
	}

	@Test
	void ca10_6_id_enorme_vira_o_overflow_do_sqlite3_do_python_e_nao_derruba() {
		// Alinhado ao Python (db.py cancelar_lembrete): o int() converte, mas o sqlite3 não liga inteiro fora de 64 bits e
		// levanta OverflowError("Python int too large to convert to SQLite INTEGER"), que o laço devolve como "Erro: ..."
		var r = usar("cancelar_lembrete", entrada("id", "99999999999999999999999999"));
		assertThat(r.erro()).isTrue();
		assertThat(r.texto()).isEqualTo("Erro: Python int too large to convert to SQLite INTEGER");
	}

	@Test
	void ca10_6_texto_do_lembrete_com_unicode_e_quebra_de_linha_volta_inteiro_na_listagem_do_banco() {
		String texto = "reunião ☕ 日本語\nsegunda linha";
		var r = usar("criar_lembrete", entrada("quando", futuro(30), "texto", texto));
		assertThat(r.erro()).isFalse();
		assertThat(jdbc.sql("SELECT texto FROM lembrete").query(String.class).single()).isEqualTo(texto);
	}
}
