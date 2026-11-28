package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

import tools.jackson.databind.JsonNode;

/**
 * CAR.16 e a parte entre clientes do CAR.23 (spec R): o cliente A não lista, não lê (404 no id de B) nem emite em B; o marco e o mensal de A não aparecem em B; a tarefa
 * emite cada um no seu {@code tenant_id}; e a aplicação só tem SELECT e INSERT em {@code relatorio_emitido}.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.relatorios.ativo=true", "assistente.relatorios.marcos.ativo=true", "assistente.relatorios.mensal.ativo=true",
		"assistente.relatorios.tarefas-de-fundo=false", "assistente.relatorios.conta-em-reais.ativo=true", "assistente.proximo-passo.ativo=true"})
class RelatoriosEntreClientesTest extends TesteDaEquipe {

	private static final String PERIODO = "{\"desde\":\"2026-10-12\",\"ate\":\"2026-10-14\"}";
	private static final Map<String, String> GESTAO = Map.of("atendimento_indicadores", "ver", "cliente_relatorio", "editar");

	@Autowired
	private br.com.confirmia.assistente.atendimento.relatorios.MarcosDoRelatorio marcos;

	private String tokenA;
	private String tokenB;

	@BeforeEach
	void cenario() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		criarCliente(2, "Clinica Sintetica B", "ativo");
		tokenA = usuario(1, 190, "gestao.a");
		tokenB = usuario(2, 290, "gestao.b");
	}

	private String usuario(long cliente, long id, String login) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login + "', 'x', false, now(), now())");
		GESTAO.forEach((funcao, nivel) -> comandos
				.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + funcao + "', '" + nivel + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	private static void aprovadoEm(long cliente, String instanteComOffset) {
		naCamada("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em) VALUES (" + cliente
				+ ", 1, 'estetica', 'equipe', now(), '" + instanteComOffset + "')");
	}

	@Test
	void car16_a_nao_lista_nao_le_nem_emite_em_b() {
		long idDeB = corpo(pedirFora("POST", "/api/cliente/relatorios", tokenB, PERIODO)).get("id").asLong();
		long idDeA = corpo(pedirFora("POST", "/api/cliente/relatorios", tokenA, PERIODO)).get("id").asLong();
		assertThat(idDeA).isNotEqualTo(idDeB);

		JsonNode listaDeA = corpo(obterFora("/api/cliente/relatorios", tokenA));
		assertThat(listaDeA.size()).isEqualTo(1);
		assertThat(listaDeA.get(0).get("id").asLong()).isEqualTo(idDeA);
		assertThat(status(obterFora("/api/cliente/relatorios/" + idDeB, tokenA))).as("o id de B visto por A").isEqualTo(404);
		assertThat(status(obterFora("/api/cliente/relatorios/" + idDeA, tokenB))).as("o id de A visto por B").isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_emitido WHERE tenant_id = 2")).as("a emissão de A não cai em B").isEqualTo("1");
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_emitido WHERE tenant_id = 1")).isEqualTo("1");
	}

	@Test
	void car13_o_valor_medio_de_c_nao_altera_o_de_b_e_a_previa_de_c_nao_usa_o_de_b() {
		criarCliente(3, "Clinica Sintetica C", "ativo");
		String tokenC = usuario(3, 390, "gestao.c");
		assertThat(status(pedirFora("PUT", "/api/cliente/relatorios/config", tokenB, "{\"valor_medio_centavos\":35000}"))).isEqualTo(200);
		assertThat(status(pedirFora("PUT", "/api/cliente/relatorios/config", tokenC, "{\"valor_medio_centavos\":99000}"))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT valor_medio_centavos FROM relatorio_config WHERE tenant_id = 2")).as("a linha de B segue a mesma")
				.isEqualTo("35000");
		assertThat(comoSuperusuario("SELECT valor_medio_centavos FROM relatorio_config WHERE tenant_id = 3")).isEqualTo("99000");
		assertThat(corpo(obterFora("/api/cliente/relatorios/config", tokenB)).get("valor_medio_centavos").asLong()).isEqualTo(35000);
		// uma terceira clínica sem valor não herda o de B nem o de C: a prévia dela pede o valor
		criarCliente(4, "Clinica Sintetica D", "ativo");
		String tokenD = usuario(4, 490, "gestao.d");
		assertThat(corpo(obterFora("/api/cliente/relatorios/config", tokenD)).get("valor_medio_centavos").isNull()).isTrue();
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_config WHERE tenant_id = 4")).isEqualTo("0");
		var previaDeD = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", tokenD)).get("conteudo");
		assertThat(previaDeD.has("conta_em_reais")).isFalse();
		assertThat(previaDeD.get("conta_em_reais_motivo").asString()).isEqualTo("sem_valor_medio");
		var previaDeC = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", tokenC)).get("conteudo");
		assertThat(previaDeC.get("conta_em_reais").get("valor_medio_centavos").asLong()).as("a prévia de C usa o valor de C").isEqualTo(99000);
	}

	@Test
	void car16_a_tarefa_emite_cada_cliente_no_seu_tenant_e_o_mensal_de_a_nao_aparece_em_b() {
		criarCliente(3, "Clinica Sintetica C", "ativo");
		aprovadoEm(2, "2026-10-15 10:00:00-03");
		aprovadoEm(3, "2026-11-10 10:00:00-03");
		relogio.definir(LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		var resultado = ForaDoContexto.chamar(marcos::volta);
		assertThat(resultado.falhas()).isZero();
		assertThat(comoSuperusuario(
				"SELECT string_agg(tenant_id || ':' || tipo || ':' || desde, ',' ORDER BY tenant_id, tipo) FROM relatorio_emitido WHERE tipo IN ('teste_d3', 'mensal')"))
				.isEqualTo("2:mensal:2026-12-01,2:teste_d3:2026-10-15,3:mensal:2026-12-10,3:teste_d3:2026-11-10");

		// o relógio andou: o token vale uma hora a partir do instante em que é assinado
		tokenB = tokenDoUsuario(290);
		JsonNode listaDeB = corpo(obterFora("/api/cliente/relatorios", tokenB));
		long idDoMensalDeA = Long.parseLong(comoSuperusuario("SELECT id FROM relatorio_emitido WHERE tenant_id = 3 AND tipo = 'mensal'"));
		for (JsonNode item : listaDeB) {
			assertThat(item.get("id").asLong()).isNotEqualTo(idDoMensalDeA);
		}
		assertThat(status(obterFora("/api/cliente/relatorios/" + idDoMensalDeA, tokenB))).isEqualTo(404);
	}

	@Test
	void car23_a_instalacao_nao_recebe_marco_nem_mensal_mesmo_com_aprovado_em() {
		aprovadoEm(1, "2026-10-15 10:00:00-03");
		aprovadoEm(2, "2026-10-15 10:00:00-03");
		relogio.definir(LocalDateTime.of(2027, 1, 1, 7, 0, 0));
		ForaDoContexto.chamar(marcos::volta);
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_emitido WHERE tenant_id = 1")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_emitido WHERE tenant_id = 2")).as("a clínica B recebe").isNotEqualTo("0");
	}

	@Test
	void a_aplicacao_so_tem_select_e_insert_em_relatorio_emitido() {
		String privilegios = comoSuperusuario("SELECT string_agg(privilege_type, ',' ORDER BY privilege_type) FROM information_schema.role_table_grants "
				+ "WHERE table_name = 'relatorio_emitido' AND grantee = '" + PostgresDeTeste.APP + "'");
		assertThat(privilegios).isEqualTo("INSERT,SELECT");
	}
}
