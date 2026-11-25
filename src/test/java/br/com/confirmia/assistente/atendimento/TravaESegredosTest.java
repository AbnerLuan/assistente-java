package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * CA12.1 (D16): trava absoluta e segredos. Nada fora do loopback; todo teste termina com zero pedidos à AnthropicFalsa (a base
 * confere no AfterEach); com ATENDIMENTO_LLM_AUTH_VALOR=SEGREDO-SENTINELA-12A (e a URL da empresa) no ambiente do teste, a
 * sentinela não aparece em log, tabela nem corpo enviado à falsa, porque a 12a nunca lê a variável; o texto das mensagens não
 * aparece em log.
 */
@TestPropertySource(properties = {"ATENDIMENTO_LLM_AUTH_VALOR=" + BaseDoAtendimento.SEGREDO_SENTINELA, "ATENDIMENTO_LLM_URL=http://127.0.0.1:1",
		"ATENDIMENTO_LLM_AUTH_CABECALHO=X-Sentinela", "ATENDIMENTO_LLM_MODO=gateway"})
@Timeout(240)
class TravaESegredosTest extends BaseDoAtendimento {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void ca12_1_toda_url_externa_do_contexto_de_teste_aponta_para_o_loopback() {
		var env = contexto.getEnvironment();
		for (String chave : List.of("assistente.evolution-url", "assistente.anthropic.url", "assistente.transcritor.url", "assistente.bot-url-interna-url",
				"assistente.hc-numeros-url", "assistente.central.url")) {
			String valor = env.getProperty(chave);
			if (valor != null && !valor.isBlank()) {
				assertThat(URI.create(valor).getHost()).as(chave).isIn("127.0.0.1", "localhost");
			}
		}
		assertThat(evo.url()).startsWith("http://127.0.0.1:");
		assertThat(PonteDasFalsas.anthropicUrl()).startsWith("http://127.0.0.1:");
		assertThat(PonteDasFalsas.transcritorUrl()).startsWith("http://127.0.0.1:");
	}

	@Test
	void ca12_1_a_12a_nunca_le_as_variaveis_da_empresa_o_padrao_continua_nao_configurado() {
		var padrao = contexto.getBean(EmpresaNaoConfigurada.class);
		assertThat(padrao.configurado()).as("ATENDIMENTO_LLM_URL está no ambiente e a 12a a ignora").isFalse();
		assertThat(padrao.gatewayAtivo()).as("ATENDIMENTO_LLM_MODO=gateway também é ignorado").isFalse();
	}

	@Test
	void ca12_1_a_sentinela_nao_aparece_em_log_tabela_nem_corpo_enviado_depois_de_um_roteiro_completo() {
		config(numA, "modo", "ia_primeiro", "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		postar("atend-a", msg(CLI).texto("TEXTO-DO-CLIENTE-12A").push("Maria"));
		esperarMensagens(numA, CLI, 1);
		atendenteDiz("TEXTO-DO-ATENDENTE-12A");
		esperarMensagens(numA, CLI, 2);
		long c = conversaId(numA, CLI);
		estado.mudarEstado(c, "ia", "painel");
		estado.transferir(c, "motivo", "ia");
		transferencias.avisar(c, null, null);
		relogio.avancar(java.time.Duration.ofMinutes(10));
		realertas.realertar();
		comando("#silenciar " + CLI_TEL);
		retencao.apagarTitular(numB, CLI);
		retencao.expurgar(java.time.LocalDateTime.of(2027, 1, 1, 4, 0));
		assentar();
		// log
		assertThat(log.tudo()).doesNotContain(SEGREDO_SENTINELA).doesNotContain("X-Sentinela").doesNotContain("TEXTO-DO-CLIENTE-12A")
				.doesNotContain("TEXTO-DO-ATENDENTE-12A");
		// corpo enviado
		for (var p : evo.pedidos()) {
			assertThat(p.corpo() == null ? "" : p.corpo()).doesNotContain(SEGREDO_SENTINELA);
		}
		// nenhuma tabela
		var tabelas = jdbc.sql(
				"SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' AND has_table_privilege(format('%I.%I', schemaname, tablename), 'SELECT') ORDER BY tablename")
				.query(String.class).list();
		for (String t : tabelas) {
			for (Map<String, Object> coluna : jdbc
					.sql("SELECT column_name AS name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = '" + t
							+ "' ORDER BY ordinal_position")
					.query().listOfRows()) {
				String nome = (String) coluna.get("name");
				long achados = jdbc.sql("SELECT count(*) FROM \"" + t + "\" WHERE CAST(\"" + nome + "\" AS TEXT) LIKE ?").param("%" + SEGREDO_SENTINELA + "%")
						.query(Long.class).single();
				assertThat(achados).as(t + "." + nome).isZero();
			}
		}
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
		assertThat(PonteDasFalsas.anthropicCorpos()).isEmpty();
	}

	@Test
	void ca12_1_a_chave_da_anthropic_so_e_lida_como_booleano_e_nunca_aparece_em_log_ou_tabela() {
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		assertThat(provedor.nuvemAtiva()).isFalse();
		String chave = PonteDasFalsas.anthropicChave();
		assertThat(log.tudo()).doesNotContain(chave);
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE CAST(ia_instrucoes AS TEXT) LIKE ? OR CAST(ia_base AS TEXT) LIKE ?")
				.params("%" + chave + "%", "%" + chave + "%").query(Long.class).single()).isZero();
	}

	@Test
	void ca12_1_so_a_evolution_falsa_recebe_sendtext_e_nunca_pela_instancia_do_outro_perfil() {
		comandoSemEsperar();
		for (var e : todosOsEnvios()) {
			assertThat(e.instancia()).startsWith("atend-");
		}
		assertThat(evo.semChave()).isEmpty();
		assertThat(evo.estranhas()).isEmpty();
	}

	private void comandoSemEsperar() {
		semearConversa(numA, CLI, "Maria", "humano");
		assertThat(comando("#ia " + CLI_TEL)).isEqualTo("✅ IA reativada para Maria");
	}
}
