package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import tools.jackson.databind.JsonNode;

/**
 * O "pronto" da F4 (spec F4, F4b, CAF4.16 e CAF4.17): dois clientes, A e B, cada um com conversas, usuários e auditoria, e um membro da equipe. O membro abre acesso aos dois
 * pela rota e chama as rotas de lista com cada token: vê os dados de A com o token de A e os de B com o de B, nunca misturados; a auditoria de A tem a linha da abertura do acesso
 * a A e não a de B, e vice-versa. O cliente nunca vê a camada: uma conexão de B lê zero linhas das tabelas da equipe e a lista de clientes da equipe devolve vazio (o resto das
 * rotas, com os sentinelas da camada, está em {@code RotasEntreClientes*Test}). Cada teste cria os próprios clientes e o próximo teste os limpa.
 */
class EquipeEntreClientesTest extends TesteDaEquipe {

	private static final long A = 1;
	private static final long B = 2;
	private static final String MARCA_DE_A = "-1-0";
	private static final String MARCA_DE_B = "-2-0";

	@BeforeEach
	void semearAEB() {
		var banco = PostgresDeTeste.compartilhado();
		criarCliente(B, "Cliente B", "ativo");
		banco.semearComoDono(A, SementeDeTodasAsTabelas.doCliente(A));
		banco.semearComoDono(B, SementeDeTodasAsTabelas.doCliente(B));
	}

	/** As rotas de lista (GET sem variável no caminho) do contrato do PESSOAL, como o {@code rotas-entre-clientes.json} as classifica. */
	private static List<String> rotasDeLista() throws IOException {
		JsonNode classes = JSON.readTree(Files.readString(Path.of("src/test/resources/isolamento/rotas-entre-clientes.json"), StandardCharsets.UTF_8))
				.get("pessoal");
		var lista = new ArrayList<String>();
		for (var e : classes.properties()) {
			String rota = e.getKey();
			boolean consultaSimples = rota.startsWith("GET ") && !rota.contains("{") && e.getValue().get("classe").asString().equals("lista");
			if (consultaSimples && e.getValue().path("chamar").asBoolean(true) && !e.getValue().path("pode_401").asBoolean(false)) {
				lista.add(rota.substring(4));
			}
		}
		return lista;
	}

	private String auditoriaDe(long cliente, String coluna) {
		String valor = comoSuperusuario(
				"SELECT string_agg(" + coluna + "::text, '|' ORDER BY id) FROM painel_auditoria WHERE tenant_id = " + cliente + " AND login LIKE 'equipe:%'");
		return valor == null ? "" : valor;
	}

	@Test
	void caf4_16_o_membro_ve_os_dados_de_cada_cliente_com_o_token_de_cada_acesso_sem_misturar() throws IOException {
		String doMembro = tokenDoDonoDaEquipe();
		var abrirA = abrirAcesso(doMembro, A, "ver", null);
		var abrirB = abrirAcesso(doMembro, B, "ver", null);
		assertThat(status(abrirA)).isEqualTo(201);
		assertThat(status(abrirB)).isEqualTo(201);
		String tokenA = tokenDaResposta(abrirA);
		String tokenB = tokenDaResposta(abrirB);
		long acessoA = acessoDoToken(tokenA);
		long acessoB = acessoDoToken(tokenB);
		assertThat(acessoA).isNotEqualTo(acessoB);

		var conversasA = obterFora("/api/conversas", tokenA);
		var conversasB = obterFora("/api/conversas", tokenB);
		assertThat(status(conversasA)).isEqualTo(200);
		assertThat(status(conversasB)).isEqualTo(200);
		assertThat(texto(conversasA)).contains(MARCA_DE_A).doesNotContain(MARCA_DE_B);
		assertThat(texto(conversasB)).contains(MARCA_DE_B).doesNotContain(MARCA_DE_A);

		var listas = rotasDeLista();
		assertThat(listas).as("as rotas de lista do contrato").contains("/api/conversas", "/api/numeros", "/api/agentes").hasSizeGreaterThan(5);
		int comDado = 0;
		for (String rota : listas) {
			var deA = obterFora(rota, tokenA);
			var deB = obterFora(rota, tokenB);
			assertThat(status(deA)).as(rota + " com o token de A").isLessThan(500);
			assertThat(status(deB)).as(rota + " com o token de B").isLessThan(500);
			assertThat(texto(deA)).as(rota + " com o token de A não traz dado de B").doesNotContain(MARCA_DE_B);
			assertThat(texto(deB)).as(rota + " com o token de B não traz dado de A").doesNotContain(MARCA_DE_A);
			if (texto(deA).contains(MARCA_DE_A) && texto(deB).contains(MARCA_DE_B)) {
				comDado++;
			}
		}
		assertThat(comDado).as("listas em que cada token enxerga as sementes do próprio cliente (o controle da busca)").isGreaterThanOrEqualTo(3);

		// a auditoria de cada cliente tem a abertura dele e só dela
		assertThat(auditoriaDe(A, "alvo")).isEqualTo("{\"acesso_id\": " + acessoA + "}");
		assertThat(auditoriaDe(B, "alvo")).isEqualTo("{\"acesso_id\": " + acessoB + "}");
		assertThat(auditoriaDe(A, "rota")).isEqualTo("/api/equipe/clientes/{id}/acesso");
		assertThat(auditoriaDe(B, "rota")).isEqualTo("/api/equipe/clientes/{id}/acesso");
		assertThat(auditoriaDe(A, "login")).isEqualTo("equipe:dono");
		assertThat(auditoriaDe(B, "login")).isEqualTo("equipe:dono");
		// e a tela da auditoria, com o token de cada acesso, mostra a de cada cliente (o dono vê as linhas da equipe)
		assertThat(texto(obterFora("/api/auditoria?limite=200", tokenA))).contains("\"acesso_id\":" + acessoA + "}")
				.doesNotContain("\"acesso_id\":" + acessoB + "}");
		assertThat(texto(obterFora("/api/auditoria?limite=200", tokenB))).contains("\"acesso_id\":" + acessoB + "}")
				.doesNotContain("\"acesso_id\":" + acessoA + "}");
	}

	@Test
	void caf4_16_encerrar_um_acesso_nao_derruba_o_do_outro_cliente_e_cada_um_grava_a_sua_linha() {
		String doMembro = tokenDoDonoDaEquipe();
		String tokenA = tokenDaResposta(abrirAcesso(doMembro, A, "ver", null));
		String tokenB = tokenDaResposta(abrirAcesso(doMembro, B, "ver", null));
		assertThat(status(pedirFora("DELETE", "/api/equipe/acessos/" + acessoDoToken(tokenA), doMembro, null))).isEqualTo(204);
		assertThat(status(obterFora("/api/conversas", tokenA))).isEqualTo(401);
		assertThat(status(obterFora("/api/conversas", tokenB))).isEqualTo(200);
		assertThat(auditoriaDe(A, "metodo")).isEqualTo("POST|DELETE");
		assertThat(auditoriaDe(B, "metodo")).isEqualTo("POST");
	}

	@Test
	void caf4_17_uma_conexao_de_b_le_zero_linhas_da_camada_e_a_lista_de_clientes_da_equipe_devolve_vazio() throws SQLException {
		// a camada tem de que ler: o membro abriu um acesso e há um modelo comercial
		abrirAcesso(tokenDoDonoDaEquipe(), B, "ver", null);
		naCamada("INSERT INTO equipe.plano (codigo, nome, preco_mensal_centavos) VALUES ('p', 'Plano', 100)",
				"INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em) VALUES (2, 'R', 'D', 'c@x.test', now(), now())",
				"INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) VALUES (2, 1, 'mensal', 'ativa', now(), now())",
				"INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, criado_em) VALUES (1, 2, 100, 'pix', 'pendente', current_date, now())");
		var banco = PostgresDeTeste.compartilhado();
		for (var fonte : List.of(banco.comoAppDoCliente(B), banco.comoAppDoCliente(A), banco.comoAppSemCliente())) {
			try (Connection c = fonte.getConnection(); var s = c.createStatement()) {
				for (String tabela : List.of("membro", "acesso", "conta", "plano", "assinatura", "pagamento")) {
					try (var rs = s.executeQuery("SELECT count(*) FROM equipe." + tabela)) {
						rs.next();
						assertThat(rs.getLong(1)).as("equipe." + tabela + " numa conexão de cliente").isZero();
					}
				}
				try (var rs = s.executeQuery("SELECT count(*) FROM equipe.clientes()")) {
					rs.next();
					assertThat(rs.getLong(1)).as("equipe.clientes() fora da camada").isZero();
				}
			}
		}
		try (Connection c = banco.comoAppNaCamada().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM equipe.clientes()")) {
			rs.next();
			assertThat(rs.getLong(1)).as("na camada, a lista traz os dois").isEqualTo(2);
		}
	}
}
