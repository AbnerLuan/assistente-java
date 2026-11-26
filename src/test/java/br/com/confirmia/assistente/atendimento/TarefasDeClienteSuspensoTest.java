package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.atendimento.envios.TrabalhadorDoEnvioEmMassa;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF4.22b (spec F4, F4b, D14), as tarefas de fundo do ATENDIMENTO com o cliente suspenso e o relógio fixo: os realertas, a recuperação da subida e o envio em massa
 * percorrem só os clientes ativos, então nada sai (nem pedido à empresa ou à Anthropic, nem envio) enquanto ele está suspenso; ao voltar a ativo, nada é respondido ao contato
 * pelo que chegou na suspensão (o realerta, se for devido, vai ao grupo interno, nunca ao cliente final).
 */
@Timeout(180)
class TarefasDeClienteSuspensoTest extends BaseDoAgendador {

	private static final String ANTIGO = "2026-10-01T00:00:00";

	@Autowired
	private TrabalhadorDoEnvioEmMassa trabalhador;

	@BeforeEach
	void suspender() {
		situacao("suspenso");
	}

	@AfterEach
	void reativar() {
		situacao("ativo");
	}

	private static void situacao(String situacao) {
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = '" + situacao + "' WHERE id = 1");
	}

	private void nadaSaiu() {
		assertThat(envios()).as("nenhum envio").isEmpty();
		assertThat(empresa.quantos()).isZero();
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
		assertThat(usos()).isEmpty();
	}

	@Test
	void caf4_22b_o_realerta_nao_sai_com_o_cliente_suspenso_e_ao_voltar_nada_vai_ao_contato() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(c, "user", "quero falar com um atendente", ANTIGO);
		semearEvento(c, "transferencia", "ia", "humano", "ia", "{}", ANTIGO);
		aguardando(c, ANTIGO, "cliente suspenso", 0);
		assertThat((int) ForaDoContexto.chamar(agendador::realertarEmCadaCliente)).isZero();
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isZero();
		nadaSaiu();
		situacao("ativo");
		ForaDoContexto.chamar(agendador::realertarEmCadaCliente);
		assertThat(envios().stream().filter(e -> e.number().equals(CLI_TEL) || e.number().equals(CLI)).toList()).as("nada ao contato").isEmpty();
	}

	@Test
	void caf4_22b_a_recuperacao_da_subida_nao_toca_no_cliente_suspenso() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = 'enviando:limite_custo' WHERE conversa_id = ?").param(c).update();
		semearPedido(c, "ped-aberto", "sombra", ANTIGO, null, null, null);
		ForaDoContexto.executar(agendador::recuperarNaSubida);
		assertThat(jdbc.sql("SELECT erro IS NULL FROM atendimento_pedido WHERE pedido_id = 'ped-aberto'").query(Boolean.class).single())
				.as("o pedido segue como estava").isTrue();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		nadaSaiu();
	}

	@Test
	void caf4_22b_o_envio_em_massa_nao_dispara_item_de_cliente_suspenso() {
		String agora = agoraMais(0);
		jdbc.sql(
				"INSERT INTO atendimento_envio_lote (chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, proximo_envio_em, "
						+ "login, aceite_em, criado_em, atualizado_em) VALUES ('chave-suspenso', ?, 'oi', 30, 200, '00:00', '23:59', 'em_andamento', ?, 'master', ?, ?, ?)")
				.params(numA, ANTIGO, agora, agora, agora).update();
		long lote = jdbc.sql("SELECT max(id) FROM atendimento_envio_lote").query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, atualizado_em) VALUES (?, 0, '5542911110000', ?, 'pendente', ?)")
				.params(lote, "5542911110000@s.whatsapp.net", agora).update();
		assertThat((int) ForaDoContexto.chamar(trabalhador::ciclo)).as("nenhum item disparado").isZero();
		assertThat(jdbc.sql("SELECT estado FROM atendimento_envio_item WHERE lote_id = ?").param(lote).query(String.class).single()).isEqualTo("pendente");
		nadaSaiu();
	}
}
