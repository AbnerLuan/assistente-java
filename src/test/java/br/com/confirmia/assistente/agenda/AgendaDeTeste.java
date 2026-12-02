package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

import org.mockito.Mockito;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.application.ConfiguracaoDaAgendaPadrao;
import br.com.confirmia.assistente.agenda.application.MotorDeHorariosPadrao;
import br.com.confirmia.assistente.agenda.application.OperacoesDaAgendaPadrao;
import br.com.confirmia.assistente.agenda.application.RetencaoDaAgendaPadrao;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.equipe.FuncoesLiberadas;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;
import br.com.confirmia.assistente.base.teste.RelogioDeTeste;

/**
 * A agenda montada à mão sobre um cliente do banco de teste (sem contexto do Spring, que segura um pool pequeno): uma conexão por transação, o relógio parado e o portão aberto. O
 * padrão: America/Sao_Paulo (UTC-3), seg a sex 09:00-18:00, passo 30, uma profissional (Carla) e o serviço Corte de 60 min. O "agora" é segunda 12/10/2026 10:00 (RelogioDeTeste).
 */
final class AgendaDeTeste {

	static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
	static final String SEG_A_SEX = "{\"seg\":[[\"09:00\",\"18:00\"]],\"ter\":[[\"09:00\",\"18:00\"]],\"qua\":[[\"09:00\",\"18:00\"]],\"qui\":[[\"09:00\",\"18:00\"]],\"sex\":[[\"09:00\",\"18:00\"]]}";

	final Banco banco;
	final long cliente;
	final DataSource fonte;
	final RelogioDeTeste relogio = new RelogioDeTeste();
	final RepositorioDaAgenda repositorio;
	final PortaoDaAgenda portao;
	final TransactionTemplate transacao;
	final MotorDeHorariosPadrao motor;
	final OperacoesDaAgendaPadrao operacoes;
	final ConfiguracaoDaAgendaPadrao configuracao;
	final RetencaoDaAgendaPadrao retencao;
	final List<Object> eventos = new CopyOnWriteArrayList<>();
	final DadosFalsos dados = new DadosFalsos();

	long agendaId;
	long carlaId;
	long corteId;

	/** O que o atendimento daria à agenda padrão. */
	static final class DadosFalsos implements DadosIniciaisDaAgenda {

		List<Long> numeros = List.of();
		String horario;
		String fuso;
		String nome = "Clínica Teste";

		@Override
		public List<Long> numeros() {
			return numeros;
		}

		@Override
		public Optional<String> horarioJson() {
			return Optional.ofNullable(horario);
		}

		@Override
		public Optional<String> fuso() {
			return Optional.ofNullable(fuso);
		}

		@Override
		public String nomeDoNegocio() {
			return nome;
		}
	}

	AgendaDeTeste(Banco banco, long cliente, boolean portaoAberto) {
		this(banco, cliente, portaoAberto, SP);
	}

	/** O mesmo, com a instalação (o fuso do relógio e o padrão da agenda nova) em {@code instalacao}: o instante é o do {@link #relogio}. */
	AgendaDeTeste(Banco banco, long cliente, boolean portaoAberto, ZoneId instalacao) {
		java.time.Clock relogioDaInstalacao = new java.time.Clock() {
			@Override
			public ZoneId getZone() {
				return instalacao;
			}

			@Override
			public java.time.Clock withZone(ZoneId zona) {
				return this;
			}

			@Override
			public Instant instant() {
				return relogio.instant();
			}
		};
		this.banco = banco;
		this.cliente = cliente;
		this.fonte = banco.comoAppDoCliente(cliente);
		this.repositorio = new RepositorioDaAgenda(JdbcClient.create(fonte));
		this.transacao = new TransactionTemplate(new DataSourceTransactionManager(fonte));
		var funcoes = Mockito.mock(FuncoesLiberadas.class);
		Mockito.when(funcoes.ligada("agenda")).thenReturn(portaoAberto);
		this.portao = new PortaoDaAgenda(new PropriedadesDaAgenda(portaoAberto, 365), funcoes, JdbcClient.create(fonte));
		this.motor = new MotorDeHorariosPadrao(repositorio, portao, transacao, relogioDaInstalacao);
		this.operacoes = new OperacoesDaAgendaPadrao(repositorio, portao, motor, transacao, relogioDaInstalacao, eventos::add);
		this.configuracao = new ConfiguracaoDaAgendaPadrao(repositorio, portao, dados, transacao, relogioDaInstalacao, instalacao.getId());
		this.retencao = new RetencaoDaAgendaPadrao(repositorio, transacao, new PropriedadesDaAgenda(true, 365));
	}

	/** O cliente 1 do banco novo, portão aberto, com a agenda padrão de teste montada. */
	static AgendaDeTeste nova() {
		var t = new AgendaDeTeste(PostgresDeTeste.migrado(), 1, true);
		t.montar();
		return t;
	}

	void montar() {
		var agenda = configuracao.salvarAgenda(Agenda.padrao("Agenda de teste", "America/Sao_Paulo", SEG_A_SEX));
		agendaId = agenda.id();
		carlaId = recurso(Tipo.PROFISSIONAL, "Carla", 0);
		corteId = servico("Corte", 60, null, null, 0, true, carlaId);
	}

	long recurso(Tipo tipo, String nome, int ordem) {
		return configuracao.salvarRecurso(new Recurso(null, agendaId, tipo, nome, null, ordem, true)).id();
	}

	long servico(String nome, int duracao, Integer pausaInicio, Integer pausa, int intervalo, boolean iaPode, long... recursos) {
		var ids = new ArrayList<Long>();
		for (long r : recursos) {
			ids.add(r);
		}
		return configuracao.salvarServico(new Servico(null, agendaId, nome, duracao, pausaInicio, pausa, intervalo, iaPode, "", true, ids)).id();
	}

	/** Um horário de parede em São Paulo: "2026-10-13T15:00". */
	static Instant h(String texto) {
		return LocalDateTime.parse(texto).atZone(SP).toInstant();
	}

	/** A terça 13/10/2026 às HH:mm em São Paulo. */
	static Instant terca(String hora) {
		return h("2026-10-13T" + hora);
	}

	PedidoDeMarcacao pedido(long servicoId, Instant inicio, Origem origem) {
		return new PedidoDeMarcacao(agendaId, servicoId, null, inicio, null, null, new PedidoDeMarcacao.Contato(null, "Ana Teste", "5500000000101"), origem,
				false, false, "", null,
				new Autor(origem, origem == Origem.PAINEL ? 7L : null));
	}

	PedidoDeMarcacao pedidoDoPainel(Instant inicio) {
		return pedido(corteId, inicio, Origem.PAINEL);
	}

	PedidoDeMarcacao pedidoDaIa(Instant inicio) {
		return pedido(corteId, inicio, Origem.IA);
	}

	PedidoDeMarcacao com(PedidoDeMarcacao p, Map<Tipo, Long> recursos, boolean encaixe, boolean pendente, String waMsgId, Long conversaId) {
		return new PedidoDeMarcacao(p.agendaId(), p.servicoId(), p.titulo(), p.inicio(), p.fim(), recursos,
				new PedidoDeMarcacao.Contato(conversaId, p.contato().nome(), p.contato().telefone()),
				p.origem(), encaixe, pendente, p.observacao(), waMsgId, p.autor());
	}

	List<Opcao> livres(long servicoId, Instant de, Instant ate, int quantidade) {
		return motor.horariosLivres(new ConsultaDeHorarios(agendaId, servicoId, de, ate, null, null, quantidade));
	}

	/** Um número e uma conversa dele (ids dados), como o dono, no cliente deste teste. */
	void semearConversa(long numeroId, long conversaId, String jid) {
		banco.semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (" + numeroId + ", 'inst-ag-" + numeroId + "', 'n', now())",
				"INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (" + conversaId + ", " + numeroId + ", '" + jid
						+ "', 'individual', now())");
	}

	long contar(String tabela) {
		return consultar("SELECT count(*) FROM " + tabela);
	}

	long consultar(String sql) {
		return JdbcClient.create(fonte).sql(sql).query(Long.class).single();
	}

	static ErroDaAgenda erro(Runnable acao) {
		try {
			acao.run();
		}
		catch (ErroDaAgenda e) {
			return e;
		}
		throw new AssertionError("era esperado um ErroDaAgenda");
	}
}
