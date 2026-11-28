package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * CAP.25 e CAP.12 (spec P, P2): as três rotas novas do painel do cliente entre clientes, com a chave ligada e comportamento real (o teste do contrato, {@code RotasEntreClientes*},
 * chama com corpo mínimo). B e C são clientes que não são o da instalação, A é a instalação; cada um tem um número com texto sentinela. Um usuário de B, com todas as funções do
 * cliente, nunca lê nem muda o de C ou o de A; nenhuma resposta traz sentinela de outro cliente nem de tabela da camada da equipe.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta"})
class PainelDoClienteEntreClientesTest extends TesteDaEquipe {

	private static final long USUARIO_DE_B = 290;
	private static final long USUARIO_DE_C = 390;
	private static final List<String> SENTINELAS_DA_EQUIPE = List.of("sentinela.membro.da.equipe", "SENTINELA-MOTIVO-DO-ACESSO", "SENTINELA-DOCUMENTO");

	private String tokenDeB;
	private String tokenDeC;
	private final List<String> respostas = new ArrayList<>();

	@BeforeEach
	void semear() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		criarCliente(2, "Clinica B", "ativo");
		criarCliente(3, "Clinica C", "ativo");
		tokenDeB = usuario(2, USUARIO_DE_B, "bia.b");
		tokenDeC = usuario(3, USUARIO_DE_C, "carla.c");
		numero(1, 101, "atend-a1", "SENTINELA-DE-A");
		numero(2, 201, "atend-c2-1", "SENTINELA-DE-B");
		numero(3, 301, "atend-c3-1", "SENTINELA-DE-C");
		naCamada(
				"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('sentinela.membro.da.equipe', 'Sentinela', 'x', 'equipe', now(), now())");
	}

	private String usuario(long cliente, long id, String login) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		for (String funcao : List.of("cliente_config", "numeros", "atendimento_indicadores", "atendimento_conversas", "atendimento_exclusao")) {
			comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + funcao + "', '"
					+ (funcao.equals("atendimento_indicadores") ? "ver" : "editar") + "')");
		}
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	private static void numero(long cliente, long id, String instancia, String sentinela) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + id + ", '" + instancia + "', '" + sentinela
						+ "', '55000000" + id
						+ "', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, fuso, ia_instrucoes, ia_base, mensagem_transferencia, atualizado_em) VALUES (" + id
						+ ", 'ia_primeiro', 'America/Sao_Paulo', '"
						+ sentinela + "-INSTRUCOES', '" + sentinela + "-BASE', '" + sentinela + "-MENSAGEM', now())");
	}

	private String chamar(String metodo, String url, String token, String corpo) {
		var r = pedirFora(metodo, url, token, corpo);
		respostas.add(metodo + " " + url + " -> " + texto(r));
		return status(r) + "|" + texto(r);
	}

	private static String linhas(long cliente) {
		return comoSuperusuario(
				"SELECT coalesce(jsonb_agg(to_jsonb(c) ORDER BY numero_id), '[]')::text FROM atendimento_config c WHERE tenant_id = " + cliente);
	}

	@Test
	void cap25_b_le_so_o_proprio_numero_e_nunca_o_de_c_nem_o_de_a() {
		String proprio = chamar("GET", "/api/cliente/atendimento/201", tokenDeB, null);
		assertThat(proprio).startsWith("200|").contains("SENTINELA-DE-B-INSTRUCOES").doesNotContain("SENTINELA-DE-C").doesNotContain("SENTINELA-DE-A");
		String inexistente = chamar("GET", "/api/cliente/atendimento/999999", tokenDeB, null);
		assertThat(inexistente).startsWith("404|");
		for (long alheio : List.of(301L, 101L)) {
			String r = chamar("GET", "/api/cliente/atendimento/" + alheio, tokenDeB, null);
			assertThat(r).as("número " + alheio).startsWith("404|").doesNotContain("SENTINELA");
			assertThat(r.replace(String.valueOf(alheio), "{ID}")).isEqualTo(inexistente.replace("999999", "{ID}"));
		}
		// varre os ids vizinhos: nenhum devolve o de outro cliente
		for (int id = 1; id <= 400; id += 7) {
			String r = chamar("GET", "/api/cliente/atendimento/" + id, tokenDeB, null);
			assertThat(r).as("id " + id).doesNotContain("SENTINELA-DE-C").doesNotContain("SENTINELA-DE-A");
		}
	}

	@Test
	void cap25_o_put_de_b_com_corpo_valido_em_numero_de_c_ou_de_a_da_404_e_nada_muda() {
		String antesC = linhas(3);
		String antesA = linhas(1);
		String corpo = "{\"como_responde\":\"desligado\",\"instrucoes\":\"INVASAO\",\"informacoes\":\"INVASAO\",\"mensagem_ao_passar\":\"INVASAO\",\"avisar_sem_resposta_min\":1,\"fuso\":\"America/Bahia\","
				+ "\"horario\":{\"seg\":[[\"01:00\",\"02:00\"]]}}";
		for (long alheio : List.of(301L, 101L)) {
			assertThat(chamar("PUT", "/api/cliente/atendimento/" + alheio, tokenDeB, corpo)).as("número " + alheio).startsWith("404|");
		}
		assertThat(linhas(3)).isEqualTo(antesC);
		assertThat(linhas(1)).isEqualTo(antesA);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente WHERE tenant_id <> 2")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id IN (1, 3) AND rota LIKE '/api/cliente/atendimento/%'"))
				.isEqualTo("0");
	}

	@Test
	void cap25_o_put_de_b_no_proprio_numero_nao_mexe_em_c_nem_em_a() {
		String antesC = linhas(3);
		String antesA = linhas(1);
		assertThat(chamar("PUT", "/api/cliente/atendimento/201", tokenDeB, "{\"instrucoes\":\"novo de B\"}")).startsWith("200|");
		assertThat(linhas(3)).isEqualTo(antesC);
		assertThat(linhas(1)).isEqualTo(antesA);
		assertThat(comoSuperusuario("SELECT ia_instrucoes FROM atendimento_config WHERE numero_id = 201")).isEqualTo("novo de B");
	}

	@Test
	void cap25_a_equipe_em_acesso_a_b_nao_alcanca_o_numero_de_c_nem_de_a() {
		var acesso = abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "SENTINELA-MOTIVO-DO-ACESSO configurar a clinica");
		String token = tokenDaResposta(acesso);
		assertThat(chamar("GET", "/api/cliente/atendimento/201", token, null)).startsWith("200|");
		for (long alheio : List.of(301L, 101L)) {
			assertThat(chamar("GET", "/api/cliente/atendimento/" + alheio, token, null)).as("GET " + alheio).startsWith("404|");
			assertThat(chamar("PUT", "/api/cliente/atendimento/" + alheio, token, "{\"instrucoes\":\"x\"}")).as("PUT " + alheio).startsWith("404|");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM atendimento_config WHERE ia_instrucoes = 'x'")).isEqualTo("0");
	}

	@Test
	void cap25_primeiros_passos_de_b_nao_mexem_nos_de_c_e_vice_versa() {
		assertThat(chamar("POST", "/api/cliente/primeiros-passos", tokenDeB, "{\"acao\":\"revisei\"}")).startsWith("204|");
		assertThat(chamar("POST", "/api/cliente/primeiros-passos", tokenDeB, "{\"acao\":\"dispensar\"}")).startsWith("204|");
		assertThat(comoSuperusuario("SELECT string_agg(tenant_id::text, ',' ORDER BY tenant_id) FROM painel_do_cliente")).isEqualTo("2");
		String painelDeC = chamar("GET", "/api/cliente/painel", tokenDeC, null);
		assertThat(painelDeC).contains("\"primeiros_passos\":[").contains("{\"passo\":\"instrucoes\",\"feito\":false}");
		assertThat(chamar("POST", "/api/cliente/primeiros-passos", tokenDeC, "{\"acao\":\"revisei\"}")).startsWith("204|");
		assertThat(comoSuperusuario("SELECT string_agg(tenant_id::text, ',' ORDER BY tenant_id) FROM painel_do_cliente")).isEqualTo("2,3");
		assertThat(comoSuperusuario("SELECT primeiros_passos_dispensados_em IS NULL FROM painel_do_cliente WHERE tenant_id = 3")).isEqualTo("t");
	}

	@Test
	void cap25_nenhuma_resposta_traz_sentinela_de_outro_cliente_nem_da_camada_da_equipe() {
		naCamada("INSERT INTO equipe.plano (codigo, nome, preco_mensal_centavos) VALUES ('sentinela', 'SENTINELA-DOCUMENTO', 100)");
		chamar("GET", "/api/cliente/atendimento/201", tokenDeB, null);
		chamar("PUT", "/api/cliente/atendimento/201", tokenDeB, "{\"instrucoes\":\"ok\"}");
		chamar("GET", "/api/cliente/painel", tokenDeB, null);
		chamar("POST", "/api/cliente/primeiros-passos", tokenDeB, "{\"acao\":\"revisei\"}");
		chamar("GET", "/api/cliente/atendimento/301", tokenDeB, null);
		chamar("GET", "/api/cliente/atendimento/101", tokenDeB, null);
		chamar("PUT", "/api/cliente/atendimento/101", tokenDeB, "{\"instrucoes\":\"x\"}");
		assertThat(respostas).noneMatch(r -> r.contains("SENTINELA-DE-C") || r.contains("SENTINELA-DE-A"));
		for (String sentinela : SENTINELAS_DA_EQUIPE) {
			assertThat(respostas).as(sentinela).noneMatch(r -> r.contains(sentinela));
		}
	}
}
