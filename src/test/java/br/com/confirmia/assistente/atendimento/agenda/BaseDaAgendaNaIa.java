package br.com.confirmia.assistente.atendimento.agenda;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.atendimento.BaseDaNuvem;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Base dos testes da AG4 (a IA marcando): a nuvem simulada (Anthropic falsa no loopback, com roteiros de ferramentas), a Evolution falsa, a chave geral da agenda ligada, a função
 * {@code agenda} ligada para o cliente 1 e uma agenda ativa (seg a sex 09:00-18:00 em São Paulo, Carla, o serviço Corte de 60 min que a IA pode marcar) apontada pelo número A. O "agora"
 * é sexta 16/10/2026 14:30 em São Paulo (a base do agendador). Nenhum WhatsApp real.
 */
@Timeout(300)
@TestPropertySource(properties = "assistente.agenda.ativo=true")
public abstract class BaseDaAgendaNaIa extends BaseDaNuvem {

	static final String SEG_A_SEX = "{\\\"seg\\\":[[\\\"09:00\\\",\\\"18:00\\\"]],\\\"ter\\\":[[\\\"09:00\\\",\\\"18:00\\\"]],\\\"qua\\\":[[\\\"09:00\\\",\\\"18:00\\\"]],\\\"qui\\\":[[\\\"09:00\\\",\\\"18:00\\\"]],\\\"sex\\\":[[\\\"09:00\\\",\\\"18:00\\\"]]}";

	@Autowired
	protected ConsultasDaAgenda consultasDaAgenda;
	@Autowired
	protected OperacoesDaAgenda operacoesDaAgenda;

	@BeforeEach
	void montarAAgenda() {
		ligarAFuncao(true);
		semearAg("INSERT INTO agenda (id, nome, fuso, expediente_json, ativa, modo_ia, criado_em, atualizado_em) VALUES (1, 'A', 'America/Sao_Paulo', '"
				+ SEG_A_SEX.replace("\\\"", "\"") + "', true, 'marca', now(), now())",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (1, 1, 'profissional', 'Carla')",
				"INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min, ia_pode_marcar, nota_para_ia) VALUES (1, 1, 'Corte', 60, true, 'cabelo')",
				"INSERT INTO agenda_servico_recurso (agenda_id, servico_id, recurso_id) VALUES (1, 1, 1)",
				"INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numA + ", 1)");
	}

	@AfterEach
	void desmontarAAgenda() {
		semearAg("DELETE FROM agenda");
		ligarAFuncao(false);
	}

	protected static void semearAg(String... sql) {
		PostgresDeTeste.compartilhado().semearComoDono(1, sql);
	}

	/** A função {@code agenda} do cliente 1: com {@code false}, nenhuma linha (o padrão, desligada). */
	protected static void ligarAFuncao(boolean ligada) {
		try (Connection c = PostgresDeTeste.compartilhado().comoDonoNaCamada().getConnection(); var s = c.createStatement()) {
			s.execute("DELETE FROM equipe.funcao_do_cliente WHERE cliente_id = 1 AND funcao = 'agenda'");
			if (ligada) {
				s.execute(
						"INSERT INTO equipe.funcao_do_cliente (cliente_id, funcao, ligada, limite, motivo, feito_por, feito_em) VALUES (1, 'agenda', true, NULL, 'teste', 1, now())");
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	protected void roteiro(PonteDasFalsas.Nuvem... respostas) {
		PonteDasFalsas.nuvemRoteiro(respostas);
	}

	protected static PonteDasFalsas.Nuvem ferramenta(String nome, Map<String, Object> entrada) {
		return PonteDasFalsas.Nuvem.ferramenta(nome, entrada);
	}

	protected static PonteDasFalsas.Nuvem responder(String... mensagens) {
		return PonteDasFalsas.Nuvem.responder(mensagens);
	}

	/** Os pedidos feitos à Anthropic falsa, na ordem. */
	protected List<PonteDasFalsas.PedidoNaNuvem> chamadas() {
		return PonteDasFalsas.nuvemPedidos();
	}

	/** O contador de uma tabela da agenda, como o dono. */
	protected long contarDaAgenda(String tabela) {
		return jdbc.sql("SELECT count(*) FROM " + tabela).query(Long.class).single();
	}
}
