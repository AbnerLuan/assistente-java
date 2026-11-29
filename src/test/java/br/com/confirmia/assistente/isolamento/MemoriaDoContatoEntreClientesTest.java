package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * CAM1.5 (spec M): um cliente nunca lê nem altera a memória de outro. O cliente B chama cada rota com os ids de A (conversa, fato e número) e recebe o mesmo 404 de um id que não
 * existe; a memória de A não muda; cada cliente tem a sua, mesmo com o mesmo contato; o banco fecha as linhas de A para uma conexão de B.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.memoria-do-contato.ativo=true"})
class MemoriaDoContatoEntreClientesTest extends TesteDaEquipe {

	private static final Map<String, String> PERMISSOES = Map.of("atendimento_conversas", "editar", "cliente_config", "editar");
	private static final long NUMERO_DE_A = 611;
	private static final long NUMERO_DE_B = 612;
	private static final long CONVERSA_DE_A = 711;
	private static final long CONVERSA_DE_B = 712;
	private static final String CONTATO = "5542999990001";

	private String tokenA;
	private String tokenB;

	@BeforeEach
	void cenario() {
		criarCliente(2, "Cliente Sintetico B", "ativo");
		tokenA = usuario(1, 191, "gestao.a");
		tokenB = usuario(2, 291, "gestao.b");
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(1, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (" + NUMERO_DE_A + ", 'inst-m-a', 'A', now())",
				conversa(CONVERSA_DE_A, NUMERO_DE_A),
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + CONVERSA_DE_A + ", 'ia', now())");
		banco.semearComoDono(2, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (" + NUMERO_DE_B + ", 'inst-m-b', 'B', now())",
				conversa(CONVERSA_DE_B, NUMERO_DE_B),
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + CONVERSA_DE_B + ", 'ia', now())");
	}

	private static String conversa(long id, long numero) {
		return "INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + id + ", " + numero
				+ ", '" + CONTATO
				+ "@s.whatsapp.net', 'Contato', 'individual', 'MODULO', 'atendimento', true, now())";
	}

	private String usuario(long cliente, long id, String login) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		PERMISSOES.forEach((funcao, nivel) -> comandos
				.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + funcao + "', '" + nivel + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	private String deA() {
		return comoSuperusuario("SELECT coalesce(string_agg(texto, ',' ORDER BY id), '') FROM memoria_fato WHERE tenant_id = 1");
	}

	@Test
	void cam1_5_b_nao_le_nem_altera_a_memoria_de_a_e_recebe_o_mesmo_404_de_um_id_que_nao_existe() {
		var criado = pedirFora("POST", "/api/atendimento/conversas/" + CONVERSA_DE_A + "/memoria/fatos", tokenA, "{\"texto\":\"Prefere terça\"}");
		assertThat(status(criado)).isEqualTo(201);
		long fato = corpo(criado).get("id").asLong();
		assertThat(status(pedirFora("PUT", "/api/atendimento/conversas/" + CONVERSA_DE_A + "/memoria", tokenA,
				"{\"nome_preferido\":\"Aninha\",\"sobre\":\"Cliente de A\"}")))
				.isEqualTo(200);
		String antes = deA();

		var verDeA = obterFora("/api/atendimento/conversas/" + CONVERSA_DE_A + "/memoria", tokenB);
		var verInexistente = obterFora("/api/atendimento/conversas/9999999/memoria", tokenB);
		assertThat(status(verDeA)).isEqualTo(404);
		assertThat(texto(verDeA).replace(String.valueOf(CONVERSA_DE_A), "{ID}")).isEqualTo(texto(verInexistente).replace("9999999", "{ID}"));
		assertThat(texto(verDeA)).doesNotContain("Prefere").doesNotContain("Aninha").doesNotContain("Cliente de A");

		String c = "/api/atendimento/conversas/" + CONVERSA_DE_A + "/memoria";
		assertThat(status(pedirFora("POST", c + "/fatos", tokenB, "{\"texto\":\"Invasor\"}"))).isEqualTo(404);
		assertThat(status(pedirFora("PUT", c + "/fatos/" + fato, tokenB, "{\"texto\":\"Invasor\"}"))).isEqualTo(404);
		assertThat(status(pedirFora("DELETE", c + "/fatos/" + fato, tokenB, null))).isEqualTo(404);
		assertThat(status(pedirFora("PUT", c, tokenB, "{\"sobre\":\"Invasor\"}"))).isEqualTo(404);
		assertThat(status(pedirFora("DELETE", c, tokenB, null))).isEqualTo(404);
		assertThat(status(obterFora("/api/atendimento/numeros/" + NUMERO_DE_A + "/memoria", tokenB))).isEqualTo(404);
		assertThat(status(pedirFora("PUT", "/api/atendimento/numeros/" + NUMERO_DE_A + "/memoria", tokenB, "{\"lembrar\":true}"))).isEqualTo(404);

		assertThat(deA()).as("a memória de A não mudou").isEqualTo(antes).isEqualTo("Prefere terça");
		assertThat(comoSuperusuario("SELECT sobre FROM memoria_contato WHERE tenant_id = 1")).isEqualTo("Cliente de A");
		assertThat(comoSuperusuario("SELECT count(*) FROM memoria_fato WHERE tenant_id = 2")).as("nada caiu em B").isEqualTo("0");
		assertThat(comoSuperusuario("SELECT count(*) FROM memoria_numero WHERE tenant_id = 2")).isEqualTo("0");
	}

	@Test
	void cam1_5_cada_cliente_tem_a_sua_memoria_mesmo_com_o_mesmo_contato() {
		pedirFora("POST", "/api/atendimento/conversas/" + CONVERSA_DE_A + "/memoria/fatos", tokenA, "{\"texto\":\"Fato de A\"}");
		pedirFora("POST", "/api/atendimento/conversas/" + CONVERSA_DE_B + "/memoria/fatos", tokenB, "{\"texto\":\"Fato de B\"}");
		var deB = corpo(obterFora("/api/atendimento/conversas/" + CONVERSA_DE_B + "/memoria", tokenB)).get("fatos");
		assertThat(deB).hasSize(1);
		assertThat(deB.get(0).get("texto").asString()).isEqualTo("Fato de B");
		assertThat(texto(obterFora("/api/atendimento/conversas/" + CONVERSA_DE_B + "/memoria", tokenB))).doesNotContain("Fato de A");
		assertThat(status(pedirFora("DELETE", "/api/atendimento/conversas/" + CONVERSA_DE_B + "/memoria", tokenB, null))).isEqualTo(200);
		assertThat(deA()).isEqualTo("Fato de A");
	}

	@Test
	void cam1_5_o_banco_fecha_as_linhas_de_a_para_uma_conexao_de_b() {
		for (String t : new String[]{"memoria_fato", "memoria_contato", "memoria_numero"}) {
			assertThat(comoSuperusuario("SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'public." + t + "'::regclass")).as(t)
					.isEqualTo("t");
			assertThat(comoSuperusuario("SELECT count(*) FROM pg_policy WHERE polrelid = 'public." + t + "'::regclass AND polname = 'isolamento_por_cliente'"))
					.as(t).isEqualTo("1");
		}
	}
}
