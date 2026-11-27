package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import tools.jackson.databind.JsonNode;

/**
 * QA da D12 de ponta a ponta com a IA falsa: aplicar o modelo, a contato conta algo de saúde, o pedido leva as regras antes das instruções, a falsa transfere
 * com {@code pergunta_de_saude} e a conversa fica com a equipe; o motivo, o evento e o que a IA escreveu não repetem o que a pessoa contou; um número que não
 * aplicou o modelo não recebe as regras (e o pedido dele é o de sempre).
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class SaudeNoNichoTest extends BaseDoNicho {

	private static final String SAUDE = "estou grávida e tomo remédio para pressão, posso fazer botox?";
	private static final String FRASE_DA_IA = "A equipe vai te responder sobre isso.";

	private ModeloDeNicho estetica() {
		return modelos.modelo("estetica").orElseThrow();
	}

	private void prepararNumeroComNicho() {
		numeroComoNovo(numA);
		assertThat(status(aplicar(numA, "{\"nicho\":\"estetica\"}"))).isEqualTo(200);
		config(numA, "modo", "ia_primeiro");
	}

	@Test
	void VE_CAV13_ponta_a_ponta_a_pergunta_de_saude_leva_as_regras_ao_provedor_e_vira_transferencia_automatica_sem_eco() {
		prepararNumeroComNicho();
		PonteDasFalsas.nuvemRoteiro(Nuvem.transferir("pergunta_de_saude", FRASE_DA_IA));
		cicloCom(SAUDE);
		JsonNode system = PonteDasFalsas.nuvemPedidos().getFirst().json().path("system");
		assertThat(system).hasSize(4);
		assertThat(system.get(1).path("text").asString()).startsWith("<regras_do_nicho>").contains(estetica().regras());
		assertThat(system.get(2).path("text").asString()).startsWith("<instrucoes_da_empresa>").contains(estetica().instrucoes());
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		assertThat(linhaDe(convA()).get("motivo_transferencia")).isEqualTo("pergunta_de_saude");
		// a IA não orienta: só a frase curta saiu ao contato, e o motivo interno nunca foi a ele
		assertThat(enviadasAo(CLI)).containsExactly(FRASE_DA_IA);
		assertThat(enviadasAo(CLI).toString()).doesNotContain("pergunta_de_saude").doesNotContain("grávida");
		// o evento da transferência não carrega o que a pessoa contou
		for (Map<String, Object> e : eventos(convA())) {
			assertThat(String.valueOf(e)).as("evento %s", e.get("tipo")).doesNotContain("grávida").doesNotContain("remédio").doesNotContain("botox");
		}
	}

	@Test
	void VE_CAV13_depois_da_transferencia_a_proxima_mensagem_nao_chama_a_IA_de_novo() {
		prepararNumeroComNicho();
		PonteDasFalsas.nuvemRoteiro(Nuvem.transferir("pergunta_de_saude", FRASE_DA_IA));
		cicloCom(SAUDE);
		int pedidosAntes = PonteDasFalsas.nuvemPedidos().size();
		PonteDasFalsas.nuvemRoteiro(Nuvem.responder("Claro, pode sim!"));
		cicloCom("e se eu parar o remédio?");
		assertThat(PonteDasFalsas.nuvemPedidos()).as("conversa com a equipe: nenhuma chamada à IA").hasSize(pedidosAntes);
		assertThat(enviadasAo(CLI)).containsExactly(FRASE_DA_IA);
	}

	@Test
	void VE_D12_o_aviso_a_equipe_diz_o_rotulo_novo_e_o_motivo_cru_nao_aparece() {
		prepararNumeroComNicho();
		PonteDasFalsas.nuvemRoteiro(Nuvem.transferir("pergunta_de_saude", FRASE_DA_IA));
		cicloCom(SAUDE);
		String aviso = transferencias.textoDoAviso(convA(), null);
		assertThat(aviso).contains("Motivo: pergunta de saúde (a equipe responde)").doesNotContain("pergunta_de_saude");
	}

	@org.junit.jupiter.api.Disabled("ACHADO DO QA (decisão de produto, não é bug de VE): Transferencias.textoDoAviso sempre põe 'Última mensagem' do contato no grupo interno; "
			+ "numa pergunta_de_saude isso repete o dado de saúde no WhatsApp. A D12 só proíbe isso no resumo do VP; reabilitar se o dono quiser o corte.")
	@Test
	void VE_D12_o_aviso_a_equipe_nao_repete_o_que_a_pessoa_contou_de_saude() {
		prepararNumeroComNicho();
		PonteDasFalsas.nuvemRoteiro(Nuvem.transferir("pergunta_de_saude", FRASE_DA_IA));
		cicloCom(SAUDE);
		String aviso = transferencias.textoDoAviso(convA(), null);
		assertThat(aviso).as("o aviso vai para um grupo de WhatsApp: D12 não quer dado de saúde repetido").doesNotContain("grávida").doesNotContain("remédio");
	}

	@Test
	void VE_D11_o_numero_que_nao_aplicou_o_modelo_nao_recebe_as_regras_mesmo_com_a_chave_ligada_e_o_vizinho_com_nicho() {
		prepararNumeroComNicho();
		numeroComoNovo(numB);
		config(numB, "modo", "sombra", "ia_instrucoes", "Instruções de B.", "ia_base", "Base de B.");
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		clienteEm("atend-b", numB, CLI2, "oi, quero saber de preço");
		vencer();
		rodarAgendador();
		var pedidos = PonteDasFalsas.nuvemPedidos();
		assertThat(pedidos).hasSize(1);
		JsonNode system = pedidos.getFirst().json().path("system");
		assertThat(system).hasSize(3);
		assertThat(pedidos.getFirst().json().toString()).doesNotContain("regras_do_nicho").doesNotContain("pergunta_de_saude");
		assertThat(system.get(1).path("text").asString()).contains("Instruções de B.");
		// e o de A, no mesmo processo, segue com as regras
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, tudo bem?");
		JsonNode deA = PonteDasFalsas.nuvemPedidos().getLast().json().path("system");
		assertThat(deA).hasSize(4);
	}

	@Test
	void VE_D12_o_texto_do_modelo_nao_manda_a_IA_perguntar_saude_e_nem_pedir_foto_e_leva_so_nome_procedimento_e_horario() {
		var m = estetica();
		for (String texto : List.of(m.instrucoes(), m.base(), m.mensagemTransferencia())) {
			assertThat(texto.toLowerCase(java.util.Locale.ROOT)).doesNotContain("alergia").doesNotContain("medicamento").doesNotContain("doença")
					.doesNotContain("gravidez").doesNotContain("cirurgia").doesNotContain("foto");
		}
		assertThat(m.regras()).contains("pergunta_de_saude").contains("Nunca leve o que a pessoa contou sobre saúde");
		for (var t : m.tentativas()) {
			assertThat(t.texto()).as("a retomada não cita nome nem procedimento").doesNotContainPattern("\\{[^}]*\\}").doesNotContain("%");
		}
	}
}
