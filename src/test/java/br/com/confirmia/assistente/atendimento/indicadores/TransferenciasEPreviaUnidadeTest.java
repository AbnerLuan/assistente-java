package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.atendimento.ContagemDeTransferencias;
import br.com.confirmia.assistente.base.erro.ErroInternoDoPython;

/**
 * CA15.7, CA15.12, CA15.1 e D10 (spec 15), unitario: ContagemDeTransferencias.grupoDaTransferencia, o _previa e o ordenar do sem
 * resposta. Valores do oraculo (indicadores._previa e sorted() no .venv). Sem Spring.
 */
class TransferenciasEPreviaUnidadeTest {

	private static String g(String origem, String dados) {
		return ContagemDeTransferencias.grupoDaTransferencia(origem, dados);
	}

	@Test
	void ca15_7_cada_origem_vira_o_seu_grupo() {
		assertThat(g("ia", "{}")).isEqualTo("ia");
		assertThat(g("atendente_mensagem", "{}")).isEqualTo("atendente");
		assertThat(g("painel", "{}")).isEqualTo("painel");
		assertThat(g("qualquer-outra", "{}")).isEqualTo("painel");
		for (String automatica : List.of("limite_hora", "erro_ia", "muitos_turnos", "sem_telefone", "limite_custo", "nao_associado",
				"falha_cadastro", "pre_agendamento")) {
			assertThat(g("sistema", "{\"motivo\": \"" + automatica + "\"}")).isEqualTo(automatica);
		}
	}

	@Test
	void ca15_7_motivo_fora_das_automaticas_numerico_ou_nulo_vira_sistema() {
		assertThat(g("sistema", "{\"motivo\": \"outro\"}")).isEqualTo("sistema");
		assertThat(g("sistema", "{\"motivo\": 7}")).isEqualTo("sistema");
		assertThat(g("sistema", "{\"motivo\": null}")).isEqualTo("sistema");
		assertThat(g("sistema", "{\"motivo\": true}")).isEqualTo("sistema");
		assertThat(g("sistema", "{}")).isEqualTo("sistema");
		assertThat(g("sistema", null)).isEqualTo("sistema");
		assertThat(g("sistema", "")).isEqualTo("sistema");
	}

	@ParameterizedTest
	@ValueSource(strings = {"{quebrado", "[]", "\"texto\"", "7", "{\"motivo\": []}", "{\"motivo\": {}}", "{\"motivo\": [\"erro_ia\"]}"})
	void ca15_7_dados_json_ilegivel_nao_objeto_ou_motivo_nao_hashavel_da_500(String dados) {
		assertThatThrownBy(() -> g("sistema", dados)).isInstanceOf(ErroInternoDoPython.class);
	}

	@Test
	void ca15_7_so_a_origem_sistema_le_o_dados_json() {
		assertThat(g("ia", "{quebrado")).isEqualTo("ia");
		assertThat(g("atendente_mensagem", "[]")).isEqualTo("atendente");
		assertThat(g("painel", "{\"motivo\": []}")).isEqualTo("painel");
	}

	@Test
	void ca15_7_rotulos_na_ordem_do_painel_e_esperam_atendente() {
		assertThat(ContagemDeTransferencias.ROTULOS.keySet()).containsExactly("ia", "limite_hora", "erro_ia", "muitos_turnos",
				"sem_telefone", "limite_custo", "nao_associado", "falha_cadastro", "pergunta_de_saude", "pre_agendamento", "atendente", "painel");
		assertThat(ContagemDeTransferencias.ROTULOS).containsEntry("ia", "pedida pela empresa").containsEntry("atendente",
				"a equipe assumiu escrevendo").containsEntry("painel", "passada pelo painel").containsEntry("limite_hora",
						"limite de respostas por hora")
				.containsEntry("erro_ia", "falhas seguidas do sistema da empresa");
		assertThat(ContagemDeTransferencias.ESPERAM_ATENDENTE).containsExactly("ia", "sistema");
	}

	/** Spec X lote 4 (X15): nenhum rótulo que a equipe lê diz "colaborador", inclusive o do motivo "nao_associado" (a massa com todos os motivos). */
	@Test
	void cax15_1_nenhum_rotulo_diz_colaborador_e_nao_associado_diz_contato() {
		assertThat(ContagemDeTransferencias.ROTULOS.values()).noneMatch(r -> r.toLowerCase(java.util.Locale.ROOT).contains("colaborador"));
		assertThat(ContagemDeTransferencias.ROTULOS).containsEntry("nao_associado", "contato não associado no sistema da empresa");
	}

	// --- _previa (CA15.12 e test_qa_spec25_envio.py::test_ca25_12_v2_..., so as asserções de indicadores._previa) ---

	private static String previa(String papel, String conteudo) {
		return SemRespostaAgora.previa(papel, conteudo);
	}

	// port: test_qa_spec25_envio.py::test_ca25_12_v2_envelope_do_pedido_e_previa_saem_sem_barra_e_com_tipo_certo
	@Test
	void ca15_12_previa_com_marcador_da_midia_e_sem_o_prefixo_de_data() {
		assertThat(previa("user", "[16/10/2026 13:00] [imagem] olha isso")).isEqualTo("[imagem] olha isso");
		assertThat(previa("user", "[16/10/2026 13:00] [imagem]")).isEqualTo("[imagem]");
		assertThat(previa("atendente", "[imagem] oi")).isEqualTo("[imagem] oi");
		assertThat(previa("user", "[24/10/2026 10:00] [imagem] foto do cliente")).isEqualTo("[imagem] foto do cliente");
		assertThat(previa("atendente", "\\[áudio] tchau")).isEqualTo("[áudio] tchau");
	}

	@Test
	void ca15_12_previa_usa_o_split_do_python_x1c_x85_nbsp_e_espacos_repetidos() {
		assertThat(previa("user", "a\u001cb\u0085c\u00a0d  e")).isEqualTo("a b c d e");
		assertThat(previa("user", "   ")).isNull();
		assertThat(previa("user", "")).isNull();
	}

	@Test
	void ca15_12_previa_corta_em_99_com_rstrip_e_reticencias() {
		assertThat(previa("user", "x".repeat(150))).isEqualTo("x".repeat(99) + "\u2026");
		assertThat(previa("user", "x".repeat(100))).isEqualTo("x".repeat(100));
		assertThat(previa("user", "x".repeat(99) + "y")).isEqualTo("x".repeat(99) + "y");
		assertThat(previa("user", "x".repeat(98) + " y" + "z".repeat(10))).isEqualTo("x".repeat(98) + "\u2026");
		assertThat(previa("user", "x".repeat(101))).isEqualTo("x".repeat(99) + "\u2026");
	}

	@Test
	void ca15_12_previa_conta_pontos_de_codigo_e_nao_corta_par_substituto() {
		String emoji = new String(Character.toChars(0x1F600));
		String r = previa("user", "é".repeat(98) + emoji.repeat(3));
		assertThat(r).isEqualTo("é".repeat(98) + emoji + "\u2026");
		assertThat(r.codePointCount(0, r.length())).isEqualTo(100);
		String marcador = previa("user", "[16/10/2026 13:00] [imagem] " + "w".repeat(200));
		assertThat(marcador).startsWith("[imagem] w").endsWith("\u2026");
		assertThat(marcador.codePointCount(0, marcador.length())).isEqualTo(100);
	}

	@Test
	void ca15_12_previa_preserva_nulo_e_rtl() {
		String rtl = "\u05e9\u05dc\u05d5\u05dd";
		assertThat(previa("user", "olá " + rtl + " \u0000 fim")).isEqualTo("olá " + rtl + " \u0000 fim");
	}

	@Test
	void ca15_12_constantes_iguais_as_do_python() {
		assertThat(SemRespostaAgora.SEM_RESPOSTA_MIN).isEqualTo(15);
		assertThat(SemRespostaAgora.LIMITE_PREVIA).isEqualTo(100);
	}

	// --- ordenar: pelo texto cru de desde, por ponto de codigo (sorted() do Python), depois por conversa_id ---

	@Test
	void ca15_12_ordenar_por_ponto_de_codigo_e_depois_por_conversa() {
		var itens = List.of(new SemRespostaAgora.Chave("😀", 1), new SemRespostaAgora.Chave("\uffff", 2),
				new SemRespostaAgora.Chave("2026-10-16T13:00:00", 9), new SemRespostaAgora.Chave("2026-10-16 13:00:00", 4),
				new SemRespostaAgora.Chave("2026-10-16T9:00:00", 3), new SemRespostaAgora.Chave("2026-10-16T13:00:00", 5));
		var r = SemRespostaAgora.ordenar(itens);
		// oraculo: ['2026-10-16 13:00:00', '2026-10-16T13:00:00', '2026-10-16T9:00:00', '\uffff', '😀']; empate por conversa_id
		assertThat(r.stream().map(SemRespostaAgora.Chave::desde).toList()).containsExactly("2026-10-16 13:00:00",
				"2026-10-16T13:00:00", "2026-10-16T13:00:00", "2026-10-16T9:00:00", "\uffff", "😀");
		assertThat(r.stream().map(SemRespostaAgora.Chave::conversaId).toList()).containsExactly(4L, 5L, 9L, 3L, 2L, 1L);
	}

	@Test
	void ca15_12_ordenar_lista_vazia() {
		assertThat(SemRespostaAgora.ordenar(List.of())).isEmpty();
	}
}
