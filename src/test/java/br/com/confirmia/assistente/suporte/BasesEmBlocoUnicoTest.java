package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * Spec U5, U14 (CAU5.14.5): o aviso "Base em bloco único: distribuir nas seções". A ficha do cliente lista os números (id e apelido) cuja base é um texto só em "Outras informações", e a
 * Visão geral da equipe conta as contas afetadas. A leitura de cada cliente é a dele (RLS): a ficha de A nunca leva o número de B, e o texto da base nunca sai. Textos sintéticos.
 */
class BasesEmBlocoUnicoTest extends BaseDoSuporte {

	private static final String ROTA = "/api/equipe/suporte/bases-em-bloco-unico";
	private static final String SENTINELA = "SENTINELA-DA-BASE-DE-A";

	private static void base(long cliente, long numero, String texto, String papel) {
		semear(cliente,
				"INSERT INTO atendimento_config (numero_id, ia_base, papel, atualizado_em) VALUES (" + numero + ", '" + texto.replace("'", "''") + "', '"
						+ papel
						+ "', now()) ON CONFLICT (numero_id) DO UPDATE SET ia_base = EXCLUDED.ia_base, papel = EXCLUDED.papel");
	}

	@BeforeEach
	void cenario() {
		numero(A, 11, "conectado", "2026-10-15T14:00:00");
		numero(A, 12, "conectado", "2026-10-15T14:00:00");
		numero(A, 13, "conectado", "2026-10-15T14:00:00");
		numero(A, 14, "conectado", "2026-10-15T14:00:00");
		numero(B, 21, "conectado", "2026-10-15T14:00:00");
		// 11: bloco único (texto solto); 12: distribuído; 13: número de comandos (não responde cliente); 14: base apagada e salva
		base(A, 11, SENTINELA + " limpeza de pele por R$ 150, aberto de seg a sex.", "atendimento");
		base(A, 12, "## Serviços e preços\nLimpeza\n\n## Outras informações\nHorário", "atendimento");
		base(A, 13, "texto solto de comandos", "comandos");
		base(A, 14, " ", "atendimento");
		base(B, 21, "## Serviços e preços\nA\n\n## Formas de pagamento\nPix", "atendimento");
	}

	private JsonNode ficha(long cliente) {
		var r = obterFora(LISTA + "/" + cliente, tokenDoDonoDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void cau5_14_5_a_ficha_lista_so_os_numeros_da_conta_com_a_base_em_bloco_unico() {
		var a = ficha(A).get("bases_em_bloco_unico");
		assertThat(a.size()).isEqualTo(1);
		assertThat(a.get(0).get("numero_id").asLong()).isEqualTo(11);
		assertThat(a.get(0).get("apelido").asString()).isEqualTo("Recepcao 11");
		assertThat(a.get(0).propertyNames()).containsExactly("numero_id", "apelido");
		assertThat(ficha(B).get("bases_em_bloco_unico").size()).as("nada de outro cliente nem de base distribuída").isZero();
	}

	@Test
	void cau5_14_5_o_texto_da_base_nunca_sai_nem_na_ficha_nem_na_contagem() {
		assertThat(texto(obterFora(LISTA + "/" + A, tokenDoDonoDaEquipe()))).doesNotContain(SENTINELA);
		assertThat(texto(obterFora(ROTA, tokenDoDonoDaEquipe()))).doesNotContain(SENTINELA);
	}

	@Test
	void cau5_14_5_a_visao_geral_conta_as_contas_afetadas_por_cliente() {
		var r = obterFora(ROTA, tokenDoDonoDaEquipe());
		assertThat(status(r)).isEqualTo(200);
		var c = corpo(r);
		assertThat(c.get("total").asInt()).isEqualTo(1);
		assertThat(c.get("contas").get(0).get("cliente_id").asLong()).isEqualTo(A);
		assertThat(c.get("contas").get(0).get("numeros").asInt()).isEqualTo(1);
		assertThat(c.get("clientes_com_falha").asInt()).isZero();
		// B passa a ter dois números em bloco único: entra na contagem, com a contagem dele
		numero(B, 22, "conectado", "2026-10-15T14:00:00");
		base(B, 22, "tudo junto", "atendimento");
		base(B, 21, "também junto", "atendimento");
		var depois = corpo(obterFora(ROTA, tokenDoDonoDaEquipe()));
		assertThat(depois.get("total").asInt()).isEqualTo(2);
		assertThat(depois.get("contas").get(0).get("cliente_id").asLong()).as("quem tem mais números primeiro").isEqualTo(B);
		assertThat(depois.get("contas").get(0).get("numeros").asInt()).isEqualTo(2);
	}

	@Test
	void cau5_14_5_a_conta_conta_cada_numero_e_o_usuario_do_painel_recebe_403() {
		semear(A, "UPDATE atendimento_config SET ia_base = 'ainda solto' WHERE numero_id = 12");
		assertThat(corpo(obterFora(ROTA, tokenDoDonoDaEquipe())).get("contas").get(0).get("numeros").asInt()).isEqualTo(2);
		String doUsuario = tokenDoUsuarioDeA();
		assertThat(status(obterFora(ROTA, doUsuario))).isEqualTo(403);
		assertThat(status(obterFora(LISTA + "/" + A, doUsuario))).isEqualTo(403);
	}
}
