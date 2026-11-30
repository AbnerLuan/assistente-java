package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CAU5.4.4 (spec U5 lote 2): a regra única "a IA responde neste número?" chega ao painel do cliente
 * ({@code ia_por_numero}, o passo "ia"), sempre do cliente do pedido.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class EstadoDaIaPorNumeroTest extends BaseDoPainelDoCliente {

	private static final String BASE = "UPDATE atendimento_config SET ia_base = E'## Serviços e preços\nLimpeza de pele: R$ 150' WHERE numero_id = ";
	private String tokenDeB;

	@BeforeEach
	void semear() {
		var funcoes = new HashMap<>(funcoesDoCliente());
		funcoes.put("atendimento_config", "ver");
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.copyOf(funcoes));
	}

	private JsonNode iaDoNumero(String token, long numeroId) {
		for (JsonNode n : corpo(painelComo(token)).get("ia_por_numero")) {
			if (n.get("numero_id").asLong() == numeroId) {
				return n;
			}
		}
		return null;
	}

	private String passoIa(String token) {
		for (JsonNode p : corpo(painelComo(token)).get("primeiros_passos")) {
			if ("ia".equals(p.get("passo").asString())) {
				return p.get("feito").toString();
			}
		}
		return "ausente";
	}

	private static void sql(long cliente, String... comandos) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos);
	}

	@Test
	void cau5_4_4_responde_quando_tudo_certo_e_o_passo_fica_feito() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		sql(2, BASE + 201);
		var ia = iaDoNumero(tokenDeB, 201);
		assertThat(ia.get("responde").asBoolean()).isTrue();
		assertThat(ia.get("motivo").asString()).isEqualTo("ia_primeiro");
		assertThat(ia.get("frase").asString()).isEqualTo("Sim: IA primeiro");
		assertThat(ia.get("conexao").asString()).isEqualTo("conectado");
		assertThat(passoIa(tokenDeB)).isEqualTo("true");
	}

	@Test
	void cau5_4_4_cada_motivo_novo_no_painel() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		sql(2, BASE + 201);
		// desconectado
		sql(2, "UPDATE numero SET status = 'desconectado' WHERE id = 201");
		assertThat(iaDoNumero(tokenDeB, 201).get("motivo").asString()).isEqualTo("desconectado");
		assertThat(passoIa(tokenDeB)).isEqualTo("false");
		// pausado
		sql(2, "UPDATE numero SET status = 'conectado' WHERE id = 201", "UPDATE atendimento_config SET modo = 'desligado' WHERE numero_id = 201");
		assertThat(iaDoNumero(tokenDeB, 201).get("motivo").asString()).isEqualTo("desligado");
		// sem serviços
		sql(2, "UPDATE atendimento_config SET modo = 'ia_primeiro', ia_base = NULL WHERE numero_id = 201");
		assertThat(iaDoNumero(tokenDeB, 201).get("motivo").asString()).isEqualTo("sem_servicos");
		// limite por hora
		sql(2, BASE + 201, "UPDATE atendimento_config SET max_respostas_hora = 0 WHERE numero_id = 201");
		assertThat(iaDoNumero(tokenDeB, 201).get("motivo").asString()).isEqualTo("limite");
	}

	@Test
	void cau5_4_4_o_passo_olha_o_principal_e_o_outro_numero_so_aparece_na_lista() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		numeroDoCliente(2, 202, "atend-b2", "desconectado");
		sql(2, BASE + 201, BASE + 202, "UPDATE numero SET principal = true WHERE id = 201");
		assertThat(passoIa(tokenDeB)).as("o principal responde, o outro caiu").isEqualTo("true");
		assertThat(iaDoNumero(tokenDeB, 202).get("motivo").asString()).isEqualTo("desconectado");
		assertThat(iaDoNumero(tokenDeB, 201).get("principal").asBoolean()).isTrue();
		sql(2, "UPDATE numero SET principal = (id = 202)");
		assertThat(passoIa(tokenDeB)).isEqualTo("false");
	}

	@Test
	void cau5_4_3_um_cliente_nunca_ve_o_numero_do_outro() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		sql(1, BASE + 101);
		assertThat(iaDoNumero(tokenDeB, 101)).isNull();
		assertThat(corpo(painelComo(tokenDeB)).get("ia_por_numero")).hasSize(1);
		assertThat(passoIa(tokenDeB)).as("o número de A não faz o passo de B").isEqualTo("false");
	}

	@Test
	void cau5_4_4_numero_inativo_nao_entra_na_lista_do_cliente() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		sql(2, "UPDATE numero SET ativo = false WHERE id = 201");
		assertThat(iaDoNumero(tokenDeB, 201)).isNull();
	}
}
