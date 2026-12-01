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
// Provedor de IA configurado (nuvem): sem ele a IA "não responde" (sem_provedor) e o passo "ia" não fecha
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.atendimento.provedor=nuvem",
		"assistente.anthropic-api-key=chave-sintetica-de-teste"})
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
		assertThat(iaDoNumero(tokenDeB, 201).get("motivo").asString()).isEqualTo("limite_hora");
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

	@Test
	void cau5_4_4_motivos_passageiros_nao_desmarcam_o_passo_mas_o_motivo_ao_vivo_aparece() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		sql(2, BASE + 201,
				"UPDATE atendimento_config SET modo = 'so_fora_do_horario', horario_json = '{\"qui\":[[\"00:00\",\"23:59\"]]}' WHERE numero_id = 201");
		var ia = iaDoNumero(tokenDeB, 201);
		assertThat(ia.get("motivo").asString()).isEqualTo("dentro_do_horario");
		assertThat(ia.get("responde").asBoolean()).isFalse();
		assertThat(passoIa(tokenDeB)).as("dentro do horário é passageiro: o passo segue feito").isEqualTo("true");
		sql(2, "UPDATE atendimento_config SET modo = 'ia_primeiro', max_respostas_hora = 0 WHERE numero_id = 201");
		assertThat(iaDoNumero(tokenDeB, 201).get("motivo").asString()).isEqualTo("limite_hora");
		assertThat(passoIa(tokenDeB)).as("limite é passageiro: o passo segue feito").isEqualTo("true");
		// o que é duradouro desmarca
		sql(2, "UPDATE atendimento_config SET max_respostas_hora = 30, modo = 'desligado' WHERE numero_id = 201");
		assertThat(passoIa(tokenDeB)).isEqualTo("false");
	}

	@Test
	void cau5_4_4_principal_inativo_e_passo_pendente_com_motivo_inativo_sem_cair_no_secundario() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		numeroDoCliente(2, 202, "atend-b2", "conectado");
		sql(2, BASE + 201, BASE + 202, "UPDATE numero SET principal = (id = 201)", "UPDATE numero SET ativo = false WHERE id = 201");
		var ia = iaDoNumero(tokenDeB, 201);
		assertThat(ia.get("motivo").asString()).isEqualTo("inativo");
		assertThat(ia.get("principal").asBoolean()).isTrue();
		assertThat(iaDoNumero(tokenDeB, 202).get("responde").asBoolean()).isTrue();
		assertThat(passoIa(tokenDeB)).as("o secundário que responde não faz o passo do principal").isEqualTo("false");
	}

	@Test
	void cau5_4_4_a_equipe_em_acesso_ver_como_le_a_ia_por_numero_do_cliente_dele_e_so_dele() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		sql(2, BASE + 201);
		sql(1, BASE + 101);
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		var lista = corpo(painelComo(acesso)).get("ia_por_numero");
		assertThat(lista).hasSize(1);
		assertThat(lista.get(0).get("numero_id").asLong()).isEqualTo(201);
		assertThat(lista.get(0).get("responde").asBoolean()).isTrue();
	}

	@Test
	void cau5_4_3_o_resumo_da_equipe_em_acesso_so_traz_os_numeros_do_cliente_do_acesso() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		var r = obterFora("/api/atendimento/numeros/resumo", acesso);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var ids = new java.util.ArrayList<Long>();
		corpo(r).forEach(n -> ids.add(n.get("numero_id").asLong()));
		assertThat(ids).containsExactly(201L);
	}
}
