package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAO3.2 e CAO.T (spec O, O3), com PostgreSQL e dois clientes: o usuário do cliente, mesmo com todas as funções gravadas no banco (as técnicas inclusive, como se alguém as tivesse dado
 * por SQL), nunca desconecta, exclui, liga/desliga, muda limites, comandos, modo (sombra) nem modelo do número: 403 em cada rota, sem mudar nada no banco. A equipe, na sessão de acesso
 * em modo editar (D7), alcança as mesmas rotas e a escrita fica na auditoria do cliente dela; em modo ver, a escrita é recusada. Nada do cliente A aparece para o usuário de B.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class OperacaoDoNumeroSoDaEquipeTest extends BaseDoPainelDoCliente {

	private static final long NUMERO_DE_B = 201;
	private static final long NUMERO_DE_A = 101;

	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", todasAsFuncoes());
		numeroDoCliente(2, NUMERO_DE_B, "atend-b1", "conectado");
		numeroDoCliente(1, NUMERO_DE_A, "atend-a1", "conectado");
	}

	/** Método, caminho e corpo de cada rota de operação do número (a lista do CAO3.2). */
	private Map<String, String[]> rotasDeOperacao(long numero) {
		var rotas = new LinkedHashMap<String, String[]>();
		rotas.put("desconectar", new String[]{"POST", "/api/numeros/" + numero + "/desconectar", null});
		rotas.put("excluir", new String[]{"DELETE", "/api/numeros/" + numero, null});
		rotas.put("ligar-desligar", new String[]{"PATCH", "/api/numeros/" + numero, "{\"ativo\":false}"});
		rotas.put("renomear", new String[]{"PATCH", "/api/numeros/" + numero, "{\"apelido\":\"Trocado\"}"});
		rotas.put("webhook", new String[]{"POST", "/api/numeros/" + numero + "/sincronizar-webhook", null});
		rotas.put("limites", new String[]{"PUT", "/api/atendimento/numeros/" + numero + "/config", "{\"limite_diario_usd\":5}"});
		rotas.put("modo-sombra", new String[]{"PUT", "/api/atendimento/numeros/" + numero + "/config", "{\"modo\":\"sombra\"}"});
		rotas.put("comandos", new String[]{"PUT", "/api/atendimento/numeros/" + numero + "/config", "{\"papel\":\"comandos\"}"});
		rotas.put("modelo", new String[]{"POST", "/api/atendimento/numeros/" + numero + "/modelo", "{}"});
		rotas.put("agente", new String[]{"POST", "/api/atendimento/numeros/" + numero + "/agente/aplicar", "{}"});
		rotas.put("retomada", new String[]{"PUT", "/api/atendimento/numeros/" + numero + "/retomada", "{}"});
		return rotas;
	}

	private String estadoDoNumero(long cliente, long numero) {
		return comoSuperusuario(
				"SELECT n.apelido || '|' || n.ativo || '|' || c.modo || '|' || coalesce(c.limite_diario_usd::text, '-') FROM numero n JOIN atendimento_config c "
						+ "ON c.numero_id = n.id WHERE n.id = " + numero + " AND n.tenant_id = " + cliente);
	}

	@Test
	void cao3_2_o_usuario_do_cliente_recebe_403_em_toda_rota_de_operacao_do_proprio_numero_e_nada_muda() {
		String antes = estadoDoNumero(2, NUMERO_DE_B);
		for (var rota : rotasDeOperacao(NUMERO_DE_B).entrySet()) {
			String[] r = rota.getValue();
			var resposta = pedirFora(r[0], r[1], tokenDeB, r[2]);
			assertThat(status(resposta)).as(rota.getKey() + " " + r[0] + " " + r[1] + " -> " + texto(resposta)).isEqualTo(403);
		}
		assertThat(estadoDoNumero(2, NUMERO_DE_B)).as("nenhuma rota mudou o número").isEqualTo(antes);
		assertThat(comoSuperusuario("SELECT count(*) FROM numero WHERE id = " + NUMERO_DE_B)).isEqualTo("1");
	}

	@Test
	void cao_t_o_usuario_de_b_nao_alcanca_as_rotas_de_operacao_do_numero_de_a_nem_le_o_que_e_de_a() {
		String antesDeA = estadoDoNumero(1, NUMERO_DE_A);
		for (var rota : rotasDeOperacao(NUMERO_DE_A).entrySet()) {
			String[] r = rota.getValue();
			int status = status(pedirFora(r[0], r[1], tokenDeB, r[2]));
			assertThat(status).as(rota.getKey()).isIn(403, 404);
		}
		assertThat(estadoDoNumero(1, NUMERO_DE_A)).isEqualTo(antesDeA);
		var lista = pedirFora("GET", "/api/numeros", tokenDeB, null);
		assertThat(status(lista)).isEqualTo(200);
		assertThat(texto(lista)).contains("atend-b1").doesNotContain("atend-a1");
		assertThat(status(pedirFora("GET", "/api/atendimento/numeros/" + NUMERO_DE_A + "/ignorados", tokenDeB, null))).isEqualTo(404);
		assertThat(status(pedirFora("GET", "/api/atendimento/numeros/" + NUMERO_DE_A + "/bloqueios", tokenDeB, null))).isEqualTo(404);
	}

	@Test
	void cao3_2_a_equipe_em_acesso_de_editar_alcanca_a_operacao_e_cada_escrita_fica_na_auditoria_do_cliente() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "operar o número a pedido"));
		var desligar = pedirFora("PATCH", "/api/numeros/" + NUMERO_DE_B, acesso, "{\"ativo\":false}");
		assertThat(status(desligar)).as(texto(desligar)).isEqualTo(200);
		var limites = pedirFora("PUT", "/api/atendimento/numeros/" + NUMERO_DE_B + "/config", acesso, "{\"limite_diario_usd\":5}");
		assertThat(status(limites)).as(texto(limites)).isEqualTo(200);
		assertThat(estadoDoNumero(2, NUMERO_DE_B)).contains("|false|ia_primeiro|5");
		assertThat(comoSuperusuario(
				"SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2 AND metodo IN ('PATCH', 'PUT') AND login LIKE 'equipe:%' AND rota IN "
						+ "('/api/numeros/{id}', '/api/atendimento/numeros/{numero_id}/config')"))
				.as("as duas escritas ficam na auditoria de B, com o membro").isEqualTo("2");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = 1 AND login LIKE 'equipe:%' AND metodo IN ('PATCH', 'PUT')"))
				.as("nada na de A")
				.isEqualTo("0");
	}

	@Test
	void cao3_2_a_equipe_em_acesso_de_ver_e_barrada_na_escrita_e_a_recusa_fica_na_auditoria() {
		String ver = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		String antes = estadoDoNumero(2, NUMERO_DE_B);
		var r = pedirFora("PATCH", "/api/numeros/" + NUMERO_DE_B, ver, "{\"ativo\":false}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"somente_leitura\"}");
		assertThat(estadoDoNumero(2, NUMERO_DE_B)).isEqualTo(antes);
		assertThat(
				comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = 2 AND metodo = 'PATCH' AND status = 403 AND login LIKE 'equipe:%'"))
				.isEqualTo("1");
	}
}
