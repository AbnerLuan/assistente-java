package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA07.6 (D7): o desfazer da criacao so exclui com o token igual, a instancia listada e nao pareada; na duvida nao
 * exclui, e cada motivo vai para o ERROR com o texto de numeros.py:438-463. O create "cai" depois de criar
 * ({@code criarECair}) ou o webhook falha, e o {@code aoCriar} troca o que a Evolution lista.
 */
@ExtendWith(OutputCaptureExtension.class)
class DesfazerCriacaoTest extends BaseDeConexao {

	private static final String NAO_EXCLUIDA = "Instância joao-vendas não excluída ao desfazer a criação: ";
	private static final String MANAGER = "(exclua pelo Manager se for sua)";

	private void criarECair() {
		evo.criarECair(true);
	}

	private void semDelete() {
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	// port: test_volta2_token_certo_em_cada_formato_do_fetch_exclui
	@ParameterizedTest
	@ValueSource(strings = { "token", "hash", "hash_apikey" })
	void ca07_6_token_certo_em_qualquer_dos_tres_formatos_do_fetch_exclui(String formato) {
		criarECair();
		evo.formatoToken(formato);
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		assertThat(evo.chamadas("delete")).hasSize(1);
		assertThat(evo.instancias()).doesNotContainKey("joao-vendas");
	}

	// port: test_volta2_token_certo_nao_pareada_em_estado_nao_open_exclui
	@ParameterizedTest
	@ValueSource(strings = { "close", "connecting" })
	void ca07_6_token_certo_nao_pareada_em_estado_diferente_de_open_exclui(String estadoDaInstancia) {
		criarECair();
		evo.aoCriar(nome -> evo.instancias().get(nome).estado = estadoDaInstancia);
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		assertThat(evo.chamadas("delete")).hasSize(1);
	}

	// port: test_volta2_create_timeout_token_diferente_nao_exclui
	@Test
	void ca07_6_token_diferente_nao_exclui_e_o_erro_diz_que_nao_da_para_confirmar(CapturedOutput saida) {
		criarECair();
		evo.aoCriar(nome -> evo.instancias().get(nome).token = "token-de-outra-instalacao");
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
		assertThat(evo.instancias().get("joao-vendas").token).isEqualTo("token-de-outra-instalacao");
		assertThat(saida.getAll()).contains(NAO_EXCLUIDA + "não dá para confirmar que foi criada por este bot " + MANAGER);
	}

	// port: test_volta2_token_com_prefixo_ou_sufixo_do_nosso_nao_exclui
	@ParameterizedTest
	@ValueSource(strings = { "corta", "sufixo", "caixa", "espacos", "vazio", "nulo" })
	void ca07_6_token_que_so_parece_com_o_nosso_nao_exclui(String transformacao) {
		UnaryOperator<String> f = switch (transformacao) {
			case "corta" -> t -> t.substring(0, t.length() - 1);
			case "sufixo" -> t -> t + "x";
			case "caixa" -> String::toUpperCase;
			case "espacos" -> t -> " " + t + " ";
			case "vazio" -> t -> "";
			default -> t -> null;
		};
		criarECair();
		evo.aoCriar(nome -> evo.instancias().get(nome).token = f.apply(evo.instancias().get(nome).token));
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
	}

	// port: test_volta2_token_certo_mas_pareada_nao_exclui
	@Test
	void ca07_6_instancia_pareada_pelo_owner_jid_nao_exclui(CapturedOutput saida) {
		criarECair();
		evo.aoCriar(nome -> evo.instancias().get(nome).ownerJid = JID_B);
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
		assertThat(saida.getAll()).contains(NAO_EXCLUIDA + "está pareada com um aparelho " + MANAGER);
	}

	@Test
	void ca07_6_instancia_em_estado_open_sem_owner_jid_tambem_conta_como_pareada() {
		criarECair();
		evo.aoCriar(nome -> evo.instancias().get(nome).estado = "open");
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
	}

	// port: test_volta2_fetch_nao_lista_no_desfazer_nao_exclui
	@Test
	void ca07_6_instancia_que_o_fetch_nao_lista_nao_exclui(CapturedOutput saida) {
		criarECair();
		evo.aoCriar(nome -> evo.fetchVazio(true));
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
		assertThat(saida.getAll()).contains(NAO_EXCLUIDA + "a Evolution não a listou " + MANAGER);
	}

	// port: test_volta2_fetch_falha_no_desfazer_nao_exclui_e_loga
	@Test
	void ca07_6_fetch_fora_no_desfazer_nao_exclui_e_loga_a_excecao(CapturedOutput saida) {
		criarECair();
		evo.aoCriar(nome -> evo.falhar("fetch", "500"));
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
		assertThat(saida.getAll()).contains(NAO_EXCLUIDA + "a Evolution não respondeu (ErroEvolution) " + MANAGER);
	}

	// port: test_volta2_webhook_falha_token_diferente_nao_exclui_e_nada_no_bot
	@Test
	void ca07_6_webhook_falha_com_token_diferente_nao_exclui_e_nada_fica_no_bot() {
		evo.falhar("webhook", "500");
		evo.aoReceber("webhook", p -> evo.instancias().get("joao-vendas").token = "token-de-outra-instalacao");
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
		assertThat(contarNumeros()).isEqualTo(1);
	}

	// port: test_volta2_webhook_falha_token_certo_mas_pareada_nao_exclui
	@Test
	void ca07_6_webhook_falha_com_token_certo_mas_pareada_nao_exclui_e_o_numero_e_apagado() {
		evo.falhar("webhook", "500");
		evo.aoReceber("webhook", p -> evo.instancias().get("joao-vendas").ownerJid = JID_B);
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
	}

	// port: test_volta2_fetch_falha_no_desfazer_depois_do_webhook_nao_exclui
	@Test
	void ca07_6_webhook_falha_e_fetch_fora_no_desfazer_nao_exclui() {
		evo.falhar("webhook", "500");
		evo.aoReceber("webhook", p -> evo.falhar("fetch", "500"));
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		semDelete();
	}

	// port: test_volta2_delete_404_no_desfazer_loga_possivel_orfa
	@Test
	void ca07_6_delete_com_404_dah_o_warning_de_possivel_orfa(CapturedOutput saida) {
		criarECair();
		evo.falhar("delete", "404");
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		assertThat(evo.chamadas("delete")).hasSize(1);
		assertThat(saida.getAll()).contains("Instância joao-vendas: a Evolution respondeu 404 ao excluir ao desfazer a criação; "
				+ "pode ter ficado uma instância órfã (confira no Manager)");
	}

	// port: test_volta2_delete_404_no_desfazer_do_webhook_tambem_avisa
	@Test
	void ca07_6_delete_404_no_desfazer_do_webhook_tambem_avisa(CapturedOutput saida) {
		evo.falhar("webhook", "500");
		evo.falhar("delete", "404");
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		assertThat(saida.getAll()).contains("pode ter ficado uma instância órfã");
		assertThat(linha("joao-vendas")).isNull();
	}

	// port: test_volta1_create_timeout_e_delete_falhando_502_e_log_manager, test_volta1_create_timeout_e_delete_fora_por_modo_502
	@ParameterizedTest
	@ValueSource(strings = { "500", "derrubar", "timeout", "recusada" })
	void ca07_6_delete_que_falha_da_502_loga_a_excecao_e_manda_conferir_no_manager(String modo, CapturedOutput saida) {
		criarECair();
		evo.falhar("delete", modo);
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		assertThat(evo.chamadas("delete")).hasSize(1);
		assertThat(saida.getAll()).contains(NAO_EXCLUIDA + "ErroEvolution " + MANAGER);
		assertThat(linha("joao-vendas")).isNull();
	}

	// port: test_volta2_falha_de_outra_criacao_nao_exclui_instancia_ja_criada
	@Test
	void ca07_6_a_falha_de_outra_criacao_nunca_exclui_uma_instancia_ja_criada() {
		evo.aoReceber("create", p -> evo.instancia("joao-vendas", "close", null)); // outra instalacao criou no meio-tempo
		evo.falhar("create", "500");
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(evo.instancias()).containsKey("joao-vendas");
		assertThat(linha("joao-vendas")).isNull();
	}

	// port: test_volta2_token_da_criacao_nunca_em_log_banco_nem_resposta
	@Test
	void ca07_6_o_token_da_criacao_nunca_aparece_em_log_banco_nem_resposta(CapturedOutput saida) {
		criarECair();
		evo.aoCriar(nome -> evo.instancias().get(nome).token = "x" + evo.instancias().get(nome).token);
		var falha = conectarNovo("joao-vendas", "J");
		String tokenDaFalha = evo.tokensRecebidos().getFirst();
		assertThat(texto(falha)).doesNotContain(tokenDaFalha);
		assertThat(saida.getAll()).doesNotContain(tokenDaFalha);
		assertThat(despejoDoBanco()).doesNotContain(tokenDaFalha);
		// e no sucesso
		evo.criarECair(false);
		evo.aoCriar(null);
		evo.instancias().clear();
		var ok = conectarNovo("joao-vendas", "J");
		assertThat(status(ok)).as(texto(ok)).isEqualTo(201);
		String tokenDoSucesso = evo.tokensRecebidos().getLast();
		assertThat(tokenDoSucesso).isNotEqualTo(tokenDaFalha);
		assertThat(texto(ok)).doesNotContain(tokenDoSucesso);
		assertThat(saida.getAll()).doesNotContain(tokenDoSucesso).doesNotContain(EvolutionFalsa.HASH);
		assertThat(despejoDoBanco()).doesNotContain(tokenDoSucesso).doesNotContain(EvolutionFalsa.HASH);
	}
}
