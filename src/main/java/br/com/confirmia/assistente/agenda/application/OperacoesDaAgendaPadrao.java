package br.com.confirmia.assistente.agenda.application;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Bloqueio;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoExpirado;
import br.com.confirmia.assistente.agenda.CompromissoMudou;
import br.com.confirmia.assistente.agenda.ConsultaDeHorarios;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.MotorDeHorarios;
import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeBloqueio;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas.Avaliacao;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas.Veredito;
import br.com.confirmia.assistente.agenda.domain.Intervalo;
import br.com.confirmia.assistente.agenda.domain.MaquinaDeEstados;
import br.com.confirmia.assistente.agenda.domain.MaquinaDeEstados.Acao;
import br.com.confirmia.assistente.agenda.domain.PartesDoServico;
import br.com.confirmia.assistente.agenda.domain.ValidacaoDaAgenda;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * As operações da agenda (AG1): uma transação cada, gravando compromisso, ocupações e o evento. Concorrência resolvida pelo banco: a restrição de exclusão das ocupações ({@code 23P01}) vira
 * {@code horario_ocupado} com novas opções do motor, e o índice único de {@code (conversa_id, wa_msg_id)} ({@code 23505}) devolve o compromisso que já existe. As regras de oferta valem só
 * para a IA (DA10); a equipe só esbarra na exclusão, ou passa por cima com {@code encaixe}.
 */
@Component
@NoPerfilAtendimento
public class OperacoesDaAgendaPadrao implements OperacoesDaAgenda {

	private static final String OCUPADO = "horario_ocupado";
	private static final String EXCLUSAO = "23P01";
	private static final String IMPASSE = "40P01";
	/** Até onde o motor procura novas opções depois de um horário ocupado. */
	private static final Duration BUSCA_DE_ALTERNATIVAS = Duration.ofDays(14);
	private static final Pattern TELEFONE = Pattern.compile("[0-9]{8,20}");

	private final RepositorioDaAgenda repositorio;
	private final PortaoDaAgenda portao;
	private final MotorDeHorarios motor;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final ApplicationEventPublisher eventos;
	private final RetratosDaAgenda retratos;

	public OperacoesDaAgendaPadrao(RepositorioDaAgenda repositorio, PortaoDaAgenda portao, MotorDeHorarios motor, TransactionTemplate transacao, Clock relogio,
			ApplicationEventPublisher eventos) {
		this.repositorio = repositorio;
		this.portao = portao;
		this.motor = motor;
		this.transacao = transacao;
		this.relogio = relogio;
		this.eventos = eventos;
		this.retratos = new RetratosDaAgenda(repositorio);
	}

	private static ErroDaAgenda naoEncontrado() {
		return new ErroDaAgenda("nao_encontrado");
	}

	private static boolean sqlState(Throwable erro, String estado) {
		Throwable t = erro;
		for (int fundo = 0; t != null && fundo < 20; fundo++, t = t.getCause()) {
			if (t instanceof SQLException sql && estado.equals(sql.getSQLState())) {
				return true;
			}
		}
		return false;
	}

	private static boolean horarioOcupado(RuntimeException erro) {
		// o impasse de duas operações que se cruzam (remarcações trocando de horário) é horário tomado por outra: o banco desfez esta
		return sqlState(erro, EXCLUSAO) || sqlState(erro, IMPASSE)
				|| (erro instanceof ErroDaAgenda e && OCUPADO.equals(e.codigo()) && e.alternativas().isEmpty());
	}

	/** O {@link CompromissoMudou} sai depois do commit (a AG4 reage a ele fora da transação); sem transação ativa, sai na hora. */
	private void registrar(long compromissoId, long eventoId, String tipo, Origem origem) {
		var mudou = new CompromissoMudou(compromissoId, eventoId, tipo, origem);
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					eventos.publishEvent(mudou);
				}
			});
		}
		else {
			eventos.publishEvent(mudou);
		}
	}

	// --- marcar ---

	@Override
	public Compromisso marcar(PedidoDeMarcacao pedido) {
		portao.exigir();
		try {
			return Objects.requireNonNull(transacao.execute(status -> marcarNaTransacao(pedido)));
		}
		catch (RuntimeException erro) {
			Long conversaDaMensagem = pedido.contato().conversaId();
			String waMsgId = pedido.waMsgId();
			if (conversaDaMensagem != null && waMsgId != null) {
				// A mesma mensagem pode ter sido gravada por outra chamada no meio desta (a transação desta voltou): antes de traduzir qualquer erro
				// (23505, horário ocupado pelo próprio compromisso dela, limite de futuros), devolve o que ela gravou
				var existente = transacao.execute(status -> repositorio.compromissoPorMensagem(conversaDaMensagem, waMsgId));
				if (existente != null && existente.isPresent()) {
					return existente.get();
				}
			}
			if (horarioOcupado(erro)) {
				throw new ErroDaAgenda(OCUPADO, alternativas(pedido.agendaId(), pedido.servicoId(), pedido.inicio(), primeiroRecurso(pedido.recursos())));
			}
			throw erro;
		}
	}

	private static @Nullable Long primeiroRecurso(@Nullable Map<Tipo, Long> recursos) {
		return recursos == null || recursos.isEmpty() ? null : recursos.values().iterator().next();
	}

	private Compromisso marcarNaTransacao(PedidoDeMarcacao p) {
		Instant agora = relogio.instant();
		if (p.origem() == Origem.SISTEMA) {
			throw new IllegalArgumentException("o sistema não marca compromisso");
		}
		Long conversaId = p.contato().conversaId();
		if (conversaId != null && p.waMsgId() != null) {
			var existente = repositorio.compromissoPorMensagem(conversaId, p.waMsgId());
			if (existente.isPresent()) {
				return existente.get();
			}
		}
		Agenda agenda = repositorio.agenda(p.agendaId()).orElseThrow(OperacoesDaAgendaPadrao::naoEncontrado);
		validarCampos(p);
		if (conversaId != null && !repositorio.conversaExiste(conversaId)) {
			// inexistente ou de outro cliente (o RLS a esconde): erro de domínio, nunca a violação da chave estrangeira
			throw naoEncontrado();
		}
		boolean ia = p.origem() == Origem.IA;
		if (ia && p.encaixe()) {
			throw new ErroDaAgenda("encaixe_so_da_equipe");
		}
		if (!p.inicio().isAfter(agora)) {
			throw new ErroDaAgenda("no_passado");
		}
		Instant fim;
		String titulo = p.titulo() == null ? "" : p.titulo();
		List<RecursoEscolhido> escolhidos;
		Servico servico = null;
		Integer pausaInicio = null;
		Integer pausa = null;
		int duracaoMin;
		if (p.servicoId() == null) {
			// compromisso livre (DA11): só a equipe, com título, fim e pelo menos um recurso
			if (ia) {
				throw new ErroDaAgenda("servico_nao_marcavel_pela_ia");
			}
			var erros = new LinkedHashMap<String, String>();
			if (titulo.isBlank()) {
				erros.put("titulo", "informe o título do compromisso");
			}
			if (p.fim() == null || !p.fim().isAfter(p.inicio())) {
				erros.put("fim", "o fim precisa ser depois do início");
			}
			if (p.recursos() == null || p.recursos().isEmpty()) {
				erros.put("recursos", "escolha pelo menos um recurso: sem ele o compromisso não ocuparia nada");
			}
			if (!erros.isEmpty()) {
				throw new ErrosDeValidacao(erros);
			}
			fim = Objects.requireNonNull(p.fim());
			escolhidos = recursosExplicitos(agenda, Objects.requireNonNull(p.recursos()));
			duracaoMin = 0;
			if (!p.encaixe() && !repositorio.ocupacoes(escolhidos.stream().map(RecursoEscolhido::id).toList(), p.inicio(), fim).isEmpty()) {
				// o banco só confere as ocupações que não são de encaixe: sem pedido de encaixe, a conferência completa é daqui
				throw new ErroDaAgenda(OCUPADO);
			}
		}
		else {
			servico = repositorio.servico(agenda.idGravado(), p.servicoId()).filter(Servico::ativo).orElseThrow(OperacoesDaAgendaPadrao::naoEncontrado);
			if (ia && !servico.iaPodeMarcar()) {
				throw new ErroDaAgenda("servico_nao_marcavel_pela_ia");
			}
			if (ia && conversaId != null && repositorio.contarFuturosDaConversa(agenda.idGravado(), conversaId, agora) >= agenda.maxFuturosPorContato()) {
				throw new ErroDaAgenda("limite_de_futuros");
			}
			duracaoMin = servico.duracaoMin();
			pausaInicio = servico.pausaInicioMin();
			pausa = servico.pausaMin();
			fim = p.inicio().plusSeconds(duracaoMin * 60L);
			escolhidos = escolherRecursos(agenda, servico, p.inicio(), p.recursos(), agora, ia, p.encaixe());
		}
		Situacao situacao = p.pendente() ? Situacao.PENDENTE : Situacao.MARCADO;
		Instant pendenteAte = p.pendente() ? agora.plus(Duration.ofMinutes(agenda.pendenteValidadeMin())) : null;
		long id = repositorio.inserirCompromisso(agenda.idGravado(), p.servicoId(), titulo, conversaId, p.contato().nome().strip(), p.contato().telefone(),
				p.inicio(),
				fim, situacao, p.origem(),
				p.encaixe(), p.observacao() == null ? "" : p.observacao(), pendenteAte, p.waMsgId(), p.autor().usuarioId(), agora);
		gravarOcupacoes(id, escolhidos, p.inicio(), fim, duracaoMin, pausaInicio, pausa, p.encaixe());
		// O criado de quem nasce pendente leva o início também em de_inicio: é a marca de que o compromisso nasceu pendente (os indicadores da AG8 contam o da IA só pelo aprovado)
		registrar(id, repositorio.inserirEvento(id, "criado", p.origem(), p.pendente() ? p.inicio() : null, p.inicio(), p.autor().usuarioId(), agora), "criado",
				p.origem());
		return repositorio.compromisso(id, false).orElseThrow();
	}

	private static void validarCampos(PedidoDeMarcacao p) {
		var erros = new LinkedHashMap<String, String>();
		String nomeLimpo = p.contato().nome().strip();
		int nome = nomeLimpo.codePointCount(0, nomeLimpo.length());
		if (ValidacaoDaAgenda.temNulo(p.contato().nome())) {
			erros.put("contato_nome", "não pode conter o caractere nulo");
		}
		else if (nome < 1 || nome > 120) {
			erros.put("contato_nome", "informe de 1 a 120 caracteres");
		}
		if (p.contato().telefone() != null && !TELEFONE.matcher(p.contato().telefone()).matches()) {
			erros.put("contato_telefone", "informe de 8 a 20 dígitos, ou deixe em branco");
		}
		if (ValidacaoDaAgenda.temNulo(p.titulo())) {
			erros.put("titulo", "não pode conter o caractere nulo");
		}
		else if (p.titulo() != null && p.titulo().codePointCount(0, p.titulo().length()) > 80) {
			erros.put("titulo", "use até 80 caracteres");
		}
		String observacao = p.observacao() == null ? "" : p.observacao();
		if (ValidacaoDaAgenda.temNulo(observacao)) {
			erros.put("observacao", "não pode conter o caractere nulo");
		}
		else if (observacao.codePointCount(0, observacao.length()) > 300) {
			erros.put("observacao", "use até 300 caracteres");
		}
		if (!erros.isEmpty()) {
			throw new ErrosDeValidacao(erros);
		}
	}

	/** Os recursos do compromisso livre: cada um existe, é ativo e da mesma agenda. */
	private List<RecursoEscolhido> recursosExplicitos(Agenda agenda, Map<Tipo, Long> recursos) {
		var saida = new ArrayList<RecursoEscolhido>();
		for (var e : recursos.entrySet()) {
			Recurso r = recursoDaAgenda(agenda, e.getValue());
			if (r.tipo() != e.getKey()) {
				throw new ErroDaAgenda("recurso_invalido");
			}
			saida.add(new RecursoEscolhido(r.idGravado(), r.tipo(), r.nome()));
		}
		return saida;
	}

	private Recurso recursoDaAgenda(Agenda agenda, long recursoId) {
		Recurso r = repositorio.recurso(recursoId).orElseThrow(() -> new ErroDaAgenda("recurso_invalido"));
		if (r.agendaId() != agenda.idGravado() || !r.ativo()) {
			throw new ErroDaAgenda("recurso_invalido");
		}
		return r;
	}

	/** Pergunta ao motor se o início serve e quais recursos ficam com ele: {@code recurso_invalido}, {@code fora_da_oferta} (IA) ou {@code horario_ocupado}. */
	private List<RecursoEscolhido> escolherRecursos(Agenda agenda, Servico servico, Instant inicio, @Nullable Map<Tipo, Long> pedidos, Instant agora,
			boolean ia, boolean encaixe) {
		Instant fim = inicio.plusSeconds(servico.duracaoMin() * 60L);
		var montado = retratos.montar(agenda, servico, inicio, fim);
		if (montado.faltaRecurso()) {
			throw new ErroDaAgenda("recurso_invalido");
		}
		var fixos = new EnumMap<Tipo, Long>(Tipo.class);
		if (pedidos != null) {
			for (var e : pedidos.entrySet()) {
				Recurso r = recursoDaAgenda(agenda, e.getValue());
				if (r.tipo() != e.getKey() || montado.retrato().recursos().stream().noneMatch(rec -> rec.id() == r.idGravado())) {
					throw new ErroDaAgenda("recurso_invalido");
				}
				fixos.put(r.tipo(), r.id());
			}
		}
		return avaliar(montado, agora, inicio, fixos, ia, encaixe);
	}

	private static List<RecursoEscolhido> avaliar(RetratosDaAgenda.Montado montado, Instant agora, Instant inicio, Map<Tipo, Long> fixos, boolean ia,
			boolean encaixe) {
		Avaliacao avaliacao = montado.calculo().avaliar(agora, inicio, fixos, ia, encaixe);
		if (avaliacao.veredito() == Veredito.FORA_DA_OFERTA) {
			throw new ErroDaAgenda("fora_da_oferta");
		}
		if (avaliacao.veredito() == Veredito.OCUPADO) {
			throw new ErroDaAgenda(OCUPADO);
		}
		return avaliacao.recursos().stream().map(r -> new RecursoEscolhido(r.id(), r.tipo(), r.nome())).toList();
	}

	/** As ocupações em ordem de recurso e de início (duas operações que disputam dois recursos tomam as linhas na mesma ordem: sem impasse). */
	private void gravarOcupacoes(long compromissoId, List<RecursoEscolhido> recursos, Instant inicio, Instant fim, int duracaoMin,
			@Nullable Integer pausaInicio,
			@Nullable Integer pausa, boolean encaixe) {
		var ordenados = new ArrayList<>(recursos);
		ordenados.sort(Comparator.comparingLong(RecursoEscolhido::id));
		for (RecursoEscolhido r : ordenados) {
			List<Intervalo> partes = duracaoMin == 0 ? List.of(new Intervalo(inicio, fim))
					: PartesDoServico.ocupacoes(r.tipo(), inicio, duracaoMin, pausaInicio, pausa);
			for (Intervalo parte : partes) {
				repositorio.inserirOcupacao(compromissoId, r.id(), parte, encaixe);
			}
		}
	}

	/** As novas opções do motor depois de um horário ocupado (a transação que falhou já voltou); vazio para compromisso livre ou se o motor recusa. */
	private List<Opcao> alternativas(long agendaId, @Nullable Long servicoId, Instant inicio, @Nullable Long preferido) {
		if (servicoId == null) {
			return List.of();
		}
		try {
			int ofertas = Objects.requireNonNull(transacao.execute(status -> repositorio.agenda(agendaId).map(Agenda::ofertas).orElse(3)));
			return motor.horariosLivres(new ConsultaDeHorarios(agendaId, servicoId, inicio, inicio.plus(BUSCA_DE_ALTERNATIVAS), preferido, null, ofertas));
		}
		catch (ErroDaAgenda recusado) {
			return List.of();
		}
	}

	// --- remarcar ---

	@Override
	public Compromisso remarcar(long compromissoId, Instant novoInicio, @Nullable Map<Tipo, Long> recursos, boolean encaixe, Autor autor) {
		portao.exigir();
		try {
			return Objects.requireNonNull(transacao.execute(status -> remarcarNaTransacao(compromissoId, novoInicio, recursos, encaixe, autor)));
		}
		catch (RuntimeException erro) {
			if (horarioOcupado(erro)) {
				var atual = transacao.execute(status -> repositorio.compromisso(compromissoId, false));
				if (atual != null && atual.isPresent()) {
					var c = atual.get();
					Long preferido = primeiroRecurso(recursos) != null ? primeiroRecurso(recursos)
							: c.recursos().stream().map(RecursoEscolhido::id).findFirst().orElse(null);
					throw new ErroDaAgenda(OCUPADO, alternativas(c.agendaId(), c.servicoId(), novoInicio, preferido));
				}
			}
			throw erro;
		}
	}

	private Compromisso remarcarNaTransacao(long compromissoId, Instant novoInicio, @Nullable Map<Tipo, Long> pedidos, boolean encaixe, Autor autor) {
		Instant agora = relogio.instant();
		Compromisso c = repositorio.compromisso(compromissoId, true).orElseThrow(OperacoesDaAgendaPadrao::naoEncontrado);
		Situacao nova = MaquinaDeEstados.transicao(c.situacao(), Acao.REMARCAR);
		if (!novoInicio.isAfter(agora)) {
			throw new ErroDaAgenda("no_passado");
		}
		Agenda agenda = repositorio.agenda(c.agendaId()).orElseThrow(OperacoesDaAgendaPadrao::naoEncontrado);
		boolean ia = autor.origem() == Origem.IA;
		if (ia && encaixe) {
			throw new ErroDaAgenda("encaixe_so_da_equipe");
		}
		var atuais = c.recursos();
		if (!novoInicio.equals(c.inicio())) {
			// AG6: o horário antigo abre (a vaga entra na fila na mesma transação, antes de as ocupações saírem)
			repositorio.registrarVagaDoCompromisso(compromissoId, "remarcado", agora);
		}
		// As ocupações velhas saem primeiro e as novas entram na mesma transação: quem lê de fora vê o horário velho ou o novo, nunca os dois nem nenhum
		repositorio.apagarOcupacoes(compromissoId);
		Instant novoFim;
		List<RecursoEscolhido> escolhidos;
		int duracaoMin = 0;
		Integer pausaInicio = null;
		Integer pausa = null;
		if (c.servicoId() == null) {
			novoFim = novoInicio.plus(Duration.between(c.inicio(), c.fim()));
			escolhidos = atuais;
			if (pedidos != null && !pedidos.isEmpty()) {
				escolhidos = recursosExplicitos(agenda, pedidos);
			}
			else {
				// sem escolha nova, os recursos de antes precisam seguir ativos e da agenda (DA10)
				for (RecursoEscolhido atual : atuais) {
					recursoDaAgenda(agenda, atual.id());
				}
			}
			if (ia) {
				throw new ErroDaAgenda("servico_nao_marcavel_pela_ia");
			}
			if (!encaixe && !repositorio.ocupacoes(escolhidos.stream().map(RecursoEscolhido::id).toList(), novoInicio, novoFim).isEmpty()) {
				// as ocupações velhas já saíram; o banco só confere as que não são de encaixe, então a conferência completa é daqui, como no marcar livre
				throw new ErroDaAgenda(OCUPADO);
			}
		}
		else {
			Servico servico = repositorio.servico(agenda.idGravado(), c.servicoId()).filter(Servico::ativo).orElseThrow(OperacoesDaAgendaPadrao::naoEncontrado);
			if (ia && !servico.iaPodeMarcar()) {
				throw new ErroDaAgenda("servico_nao_marcavel_pela_ia");
			}
			duracaoMin = servico.duracaoMin();
			pausaInicio = servico.pausaInicioMin();
			pausa = servico.pausaMin();
			novoFim = novoInicio.plusSeconds(duracaoMin * 60L);
			var montado = retratos.montar(agenda, servico, novoInicio, novoFim);
			if (montado.faltaRecurso()) {
				throw new ErroDaAgenda("recurso_invalido");
			}
			var fixos = new EnumMap<Tipo, Long>(Tipo.class);
			if (pedidos != null) {
				for (var e : pedidos.entrySet()) {
					Recurso r = recursoDaAgenda(agenda, e.getValue());
					if (r.tipo() != e.getKey() || montado.retrato().recursos().stream().noneMatch(rec -> rec.id() == r.idGravado())) {
						throw new ErroDaAgenda("recurso_invalido");
					}
					fixos.put(r.tipo(), r.id());
				}
			}
			else {
				// sem escolha nova, fica com quem já atendia (se ainda atende o serviço)
				for (RecursoEscolhido atual : atuais) {
					if (montado.retrato().recursos().stream().anyMatch(rec -> rec.id() == atual.id())) {
						fixos.put(atual.tipo(), atual.id());
					}
				}
			}
			escolhidos = avaliar(montado, agora, novoInicio, fixos, ia, encaixe);
		}
		Instant pendenteAte = nova == Situacao.PENDENTE ? agora.plus(Duration.ofMinutes(agenda.pendenteValidadeMin())) : null;
		gravarOcupacoes(compromissoId, escolhidos, novoInicio, novoFim, duracaoMin, pausaInicio, pausa, encaixe);
		repositorio.atualizarHorario(compromissoId, novoInicio, novoFim, nova, pendenteAte, agora);
		// o encaixe vale só para o horário novo: sem pedir de novo, o encaixe antigo não passa para ele (DAG3.5)
		repositorio.definirEncaixe(compromissoId, encaixe);
		registrar(compromissoId, repositorio.inserirEvento(compromissoId, "remarcado", autor.origem(), c.inicio(), novoInicio, autor.usuarioId(), agora),
				"remarcado",
				autor.origem());
		return repositorio.compromisso(compromissoId, false).orElseThrow();
	}

	// --- mudanças de situação ---

	@Override
	public Compromisso cancelar(long compromissoId, Autor autor) {
		return mudar(compromissoId, Acao.CANCELAR, autor, "cancelado", false);
	}

	@Override
	public Compromisso cancelarSePendente(long compromissoId, Autor autor) {
		return mudar(compromissoId, Acao.CANCELAR, autor, "cancelado", true);
	}

	@Override
	public Compromisso aprovar(long compromissoId, Autor autor) {
		return mudar(compromissoId, Acao.APROVAR, autor, "aprovado");
	}

	@Override
	public Compromisso confirmar(long compromissoId, Autor autor) {
		return mudar(compromissoId, Acao.CONFIRMAR, autor, "confirmado");
	}

	@Override
	public void registrarEnvio(long compromissoId, String tipoDoEvento) {
		if (!CONFIRMACAO_PEDIDA.equals(tipoDoEvento) && !LEMBRETE_ENVIADO.equals(tipoDoEvento) && !OFERTA_DA_ESPERA.equals(tipoDoEvento)) {
			throw new IllegalArgumentException("tipo de evento do sistema desconhecido");
		}
		portao.exigir();
		if (repositorio.inserirEventoDoSistema(compromissoId, tipoDoEvento, relogio.instant()).isEmpty()) {
			throw naoEncontrado();
		}
	}

	@Override
	public void ligarAConversa(long compromissoId, long conversaId) {
		portao.exigir();
		repositorio.ligarAConversa(compromissoId, conversaId);
	}

	@Override
	public Compromisso marcarFalta(long compromissoId, Autor autor) {
		return mudar(compromissoId, Acao.FALTOU, autor, "faltou");
	}

	@Override
	public Compromisso marcarAtendido(long compromissoId, Autor autor) {
		return mudar(compromissoId, Acao.ATENDIDO, autor, "atendido");
	}

	private Compromisso mudar(long compromissoId, Acao acao, Autor autor, String evento) {
		return mudar(compromissoId, acao, autor, evento, false);
	}

	private Compromisso mudar(long compromissoId, Acao acao, Autor autor, String evento, boolean soSePendente) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> {
			Instant agora = relogio.instant();
			Compromisso c = repositorio.compromisso(compromissoId, true).orElseThrow(OperacoesDaAgendaPadrao::naoEncontrado);
			if (soSePendente && c.situacao() != Situacao.PENDENTE) {
				throw new ErroDaAgenda("transicao_invalida");
			}
			Situacao nova = MaquinaDeEstados.transicao(c.situacao(), acao);
			if (MaquinaDeEstados.exigeInicioPassado(c.situacao(), acao) && c.inicio().isAfter(agora)) {
				throw new ErroDaAgenda("transicao_invalida");
			}
			if (!nova.ocupa()) {
				// AG6: o cancelamento abre o horário (a vaga entra na fila na mesma transação, antes de as ocupações saírem)
				repositorio.registrarVagaDoCompromisso(compromissoId, "cancelado", agora);
				repositorio.apagarOcupacoes(compromissoId);
			}
			repositorio.atualizarSituacao(compromissoId, nova, null, agora);
			registrar(compromissoId, repositorio.inserirEvento(compromissoId, evento, autor.origem(), null, null, autor.usuarioId(), agora), evento,
					autor.origem());
			return repositorio.compromisso(compromissoId, false).orElseThrow();
		}));
	}

	@Override
	public int expirarVencidos() {
		portao.exigir();
		List<CompromissoExpirado> expirados = Objects.requireNonNull(transacao.execute(status -> {
			Instant agora = relogio.instant();
			var saida = new ArrayList<CompromissoExpirado>();
			for (long id : repositorio.pendentesVencidos(agora)) {
				Compromisso c = repositorio.compromisso(id, false).orElseThrow();
				MaquinaDeEstados.transicao(c.situacao(), Acao.EXPIRAR);
				// AG6: o pendente que venceu abre o horário
				repositorio.registrarVagaDoCompromisso(id, "expirado", agora);
				repositorio.apagarOcupacoes(id);
				repositorio.atualizarSituacao(id, Situacao.CANCELADO, null, agora);
				registrar(id, repositorio.inserirEvento(id, "expirado", Origem.SISTEMA, null, null, null, agora), "expirado", Origem.SISTEMA);
				saida.add(new CompromissoExpirado(id, c.agendaId()));
			}
			return saida;
		}));
		// Só depois de gravar: quem ouve (a AG4 avisa a equipe) não participa da transação
		expirados.forEach(eventos::publishEvent);
		return expirados.size();
	}

	// --- bloqueios ---

	@Override
	public Bloqueio bloquear(PedidoDeBloqueio pedido) {
		portao.exigir();
		String origem = switch (pedido.autor().origem()) {
			case PAINEL -> "painel";
			case GRUPO -> "grupo";
			default -> throw new IllegalArgumentException("só a equipe bloqueia horário");
		};
		return Objects.requireNonNull(transacao.execute(status -> {
			Instant agora = relogio.instant();
			Agenda agenda = repositorio.agenda(pedido.agendaId()).orElseThrow(OperacoesDaAgendaPadrao::naoEncontrado);
			var erros = new LinkedHashMap<String, String>();
			if (!pedido.fim().isAfter(pedido.inicio())) {
				erros.put("fim", "o fim precisa ser depois do início");
			}
			String motivo = pedido.motivo() == null ? "" : pedido.motivo();
			if (ValidacaoDaAgenda.temNulo(motivo)) {
				erros.put("motivo", "não pode conter o caractere nulo");
			}
			else if (motivo.codePointCount(0, motivo.length()) > 80) {
				erros.put("motivo", "use até 80 caracteres");
			}
			if (!erros.isEmpty()) {
				throw new ErrosDeValidacao(erros);
			}
			if (pedido.recursoId() != null) {
				recursoDaAgenda(agenda, pedido.recursoId());
			}
			return repositorio.inserirBloqueio(agenda.idGravado(), pedido.recursoId(), new Intervalo(pedido.inicio(), pedido.fim()), motivo, origem,
					pedido.autor().usuarioId(),
					agora);
		}));
	}

	@Override
	public void removerBloqueio(long bloqueioId, Autor autor) {
		portao.exigir();
		if (autor.origem() != Origem.PAINEL && autor.origem() != Origem.GRUPO) {
			throw new IllegalArgumentException("só a equipe remove bloqueio");
		}
		Boolean removido = transacao.execute(status -> {
			// AG6: o bloqueio que sai abre o horário (a vaga entra na fila antes de o bloqueio sair)
			repositorio.registrarVagaDoBloqueio(bloqueioId, relogio.instant());
			return repositorio.apagarBloqueio(bloqueioId);
		});
		if (!Boolean.TRUE.equals(removido)) {
			throw naoEncontrado();
		}
	}
}
