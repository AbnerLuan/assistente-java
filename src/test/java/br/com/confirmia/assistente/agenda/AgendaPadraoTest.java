package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import br.com.confirmia.assistente.numeros.NumeroCriado;

/**
 * CAG1.11: com a chave geral ligada, ligar a função {@code agenda} pela rota da equipe cria, no cliente, a agenda "Agenda" desativada com o expediente e o fuso do número de menor id que
 * tem horário, um recurso profissional com o nome do negócio e os números apontados; ligar de novo, chamar {@code garantirPadrao()} duas vezes ou em paralelo não cria nada a mais; desligar
 * não apaga nada; o número criado depois é apontado.
 */
@Timeout(240)
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.agenda.ativo=true"})
class AgendaPadraoTest extends TesteDaEquipe {

	private static final long B = 2;

	@Autowired
	ConfiguracaoDaAgenda configuracao;
	@Autowired
	ApplicationEventPublisher eventos;

	@BeforeEach
	void semear() {
		criarCliente(B, "Clínica da B", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (20, 'inst-b-20', 'n20', now())",
				"INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (21, 'inst-b-21', 'n21', now())",
				"INSERT INTO atendimento_config (numero_id, horario_json, fuso, atualizado_em) VALUES (20, '{\"seg\":[[\"08:00\",\"12:00\"]]}', 'America/Manaus', now())",
				"INSERT INTO atendimento_config (numero_id, horario_json, fuso, atualizado_em) VALUES (21, '{\"ter\":[[\"14:00\",\"18:00\"]]}', 'America/Sao_Paulo', now())");
	}

	private void funcao(boolean ligada) {
		var r = pedirFora("PUT", "/api/equipe/clientes/" + B + "/acessos/agenda", tokenDoDonoDaEquipe(),
				"{\"ligada\":" + ligada + ",\"motivo\":\"teste da agenda\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	private long contar(String sql) {
		return Long.parseLong(comoSuperusuario(sql));
	}

	private void naB(Runnable acao) {
		ForaDoContexto.executar(() -> ContextoDoCliente.executar(new IdDoCliente(B), acao));
	}

	@Test
	void cag1_11_ligar_a_funcao_cria_a_agenda_padrao_desativada_com_o_horario_do_numero() {
		assertThat(contar("SELECT count(*) FROM agenda")).isZero();

		funcao(true);

		assertThat(contar("SELECT count(*) FROM agenda WHERE tenant_id = " + B)).isEqualTo(1);
		assertThat(comoSuperusuario("SELECT nome FROM agenda")).isEqualTo("Agenda");
		assertThat(comoSuperusuario("SELECT ativa FROM agenda")).isEqualTo("f");
		assertThat(comoSuperusuario("SELECT modo_ia FROM agenda")).isEqualTo("marca");
		assertThat(comoSuperusuario("SELECT fuso FROM agenda")).as("o fuso do número de menor id com horário").isEqualTo("America/Manaus");
		assertThat(comoSuperusuario("SELECT expediente_json::text FROM agenda")).contains("08:00").contains("12:00").doesNotContain("14:00");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda WHERE criada_pelo_padrao")).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT tipo || ':' || nome || ':' || ordem FROM agenda_recurso")).isEqualTo("profissional:Clínica da B:0");
		assertThat(comoSuperusuario("SELECT string_agg(numero_id::text, ',' ORDER BY numero_id) FROM agenda_numero")).isEqualTo("20,21");
	}

	@Test
	void ligar_de_novo_ou_chamar_duas_vezes_nao_cria_nada_a_mais_e_desligar_nao_apaga() {
		funcao(true);
		funcao(false);
		assertThat(contar("SELECT count(*) FROM agenda")).as("desligar não apaga").isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM agenda_recurso")).isEqualTo(1);
		funcao(true);
		assertThat(contar("SELECT count(*) FROM agenda")).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM agenda_recurso")).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM agenda_numero")).isEqualTo(2);

		naB(() -> {
			configuracao.garantirPadrao();
			configuracao.garantirPadrao();
		});
		assertThat(contar("SELECT count(*) FROM agenda")).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM agenda_recurso")).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM agenda_numero")).isEqualTo(2);
	}

	@Test
	void em_paralelo_dez_chamadas_dao_o_mesmo_resultado() throws Exception {
		funcao(true);
		comoSuperusuarioExecutar("DELETE FROM agenda_numero", "DELETE FROM agenda_recurso", "DELETE FROM agenda");
		var partida = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(10);
		try {
			var futuros = new ArrayList<java.util.concurrent.Future<?>>();
			for (int i = 0; i < 10; i++) {
				futuros.add(pool.submit(() -> {
					partida.await();
					ContextoDoCliente.executar(new IdDoCliente(B), () -> configuracao.garantirPadrao());
					return null;
				}));
			}
			partida.countDown();
			for (var f : futuros) {
				f.get(120, TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(contar("SELECT count(*) FROM agenda")).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM agenda_recurso")).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM agenda_numero")).isEqualTo(2);
	}

	@Test
	void numero_criado_depois_e_apontado_para_a_unica_agenda() {
		funcao(true);
		PostgresDeTeste.compartilhado().semearComoDono(B, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (22, 'inst-b-22', 'n22', now())");
		assertThat(contar("SELECT count(*) FROM agenda_numero WHERE numero_id = 22")).isZero();

		naB(() -> eventos.publishEvent(new NumeroCriado(22)));

		assertThat(contar("SELECT count(*) FROM agenda_numero WHERE numero_id = 22")).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM agenda")).isEqualTo(1);
	}

	@Test
	void com_duas_agendas_o_numero_novo_nao_e_apontado_por_ninguem() {
		funcao(true);
		naB(() -> configuracao.salvarAgenda(Agenda.padrao("Segunda unidade", "America/Sao_Paulo", "{}")));
		PostgresDeTeste.compartilhado().semearComoDono(B, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (23, 'inst-b-23', 'n23', now())");
		naB(() -> eventos.publishEvent(new NumeroCriado(23)));
		assertThat(contar("SELECT count(*) FROM agenda_numero WHERE numero_id = 23")).isZero();
	}

	@Test
	void sem_a_funcao_o_numero_criado_nao_toca_a_agenda() {
		PostgresDeTeste.compartilhado().semearComoDono(B, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (24, 'inst-b-24', 'n24', now())");
		naB(() -> eventos.publishEvent(new NumeroCriado(24)));
		assertThat(contar("SELECT count(*) FROM agenda")).isZero();
		assertThat(contar("SELECT count(*) FROM agenda_numero")).isZero();
	}
}
