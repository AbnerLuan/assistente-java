package br.com.confirmia.assistente.agenda.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Aviso;
import br.com.confirmia.assistente.agenda.Bloqueio;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.ConfirmacaoPulada;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.Conflito;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.PedidoDeBloqueio;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.Previa;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.RelatorioDeFaltas;
import br.com.confirmia.assistente.agenda.RecursoComUso;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.ResumoDeHoje;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.ServicoComUso;
import br.com.confirmia.assistente.agenda.ServicoParaIa;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.VaoLivre;
import br.com.confirmia.assistente.agenda.VisaoDaConfiguracao;
import br.com.confirmia.assistente.agenda.domain.Expediente;
import br.com.confirmia.assistente.agenda.domain.Intervalo;
import br.com.confirmia.assistente.agenda.domain.PartesDoServico;
import br.com.confirmia.assistente.agenda.domain.TextoDaOpcao;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaEspera;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** As leituras da agenda (AG2 e AG3). O portão fecha antes de qualquer tabela da agenda ser lida; cada leitura é uma transação só. */
@Component
@NoPerfilAtendimento
public class ConsultasDaAgendaPadrao implements ConsultasDaAgenda {

	private static final int LIMITE_DA_CONVERSA = 5;
	private static final int LIMITE_DOS_PENDENTES = 5;
	private static final Duration JANELA_DA_IA = Duration.ofDays(7);

	private final RepositorioDaAgenda repositorio;
	private final PortaoDaAgenda portao;
	private final Clock relogio;
	private final TransactionTemplate transacao;
	private final RetratosDaAgenda retratos;
	private final RepositorioDaEspera espera;

	public ConsultasDaAgendaPadrao(RepositorioDaAgenda repositorio, PortaoDaAgenda portao, Clock relogio, TransactionTemplate transacao,
			RetratosDaAgenda retratos, RepositorioDaEspera espera) {
		this.espera = espera;
		this.transacao = transacao;
		this.repositorio = repositorio;
		this.portao = portao;
		this.relogio = relogio;
		this.retratos = retratos;
	}

	private static long idDa(Agenda agenda) {
		return Objects.requireNonNull(agenda.id());
	}

	private static ErroDaAgenda naoEncontrado() {
		return new ErroDaAgenda("nao_encontrado");
	}

	private <T> T lendo(java.util.function.Supplier<T> leitura) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> leitura.get()));
	}

	@Override
	public VisaoDaConfiguracao configuracao() {
		// Uma transação só: a leitura inteira numa conexão e num retrato (o mapa de serviços consulta os recursos de cada um)
		return lendo(this::ler);
	}

	private VisaoDaConfiguracao ler() {
		Agenda agenda = agendaDoCliente();
		long id = idDa(agenda);
		var agora = relogio.instant();
		Map<Long, Long> porRecurso = repositorio.futurosPorRecurso(id, agora);
		Map<Long, Long> porServico = repositorio.futurosPorServico(id, agora);
		var recursos = repositorio.recursosDaAgenda(id).stream().map(r -> new RecursoComUso(r, porRecurso.getOrDefault(r.id(), 0L))).toList();
		var servicos = repositorio.servicosDaAgenda(id).stream().map(s -> new ServicoComUso(s, porServico.getOrDefault(s.id(), 0L))).toList();
		return new VisaoDaConfiguracao(agenda, repositorio.ligadaEm(id).orElse(null), recursos, servicos);
	}

	@Override
	public Agenda agenda() {
		return lendo(this::agendaDoCliente);
	}

	private Agenda agendaDoCliente() {
		return repositorio.agendaDoCliente().orElseThrow(ConsultasDaAgendaPadrao::naoEncontrado);
	}

	// --- compromissos e bloqueios ---

	private List<CompromissoVisto> vistos(Agenda agenda, List<Compromisso> compromissos) {
		Map<Long, String> nomes = repositorio.nomesDosServicos(idDa(agenda));
		return compromissos.stream().map(c -> new CompromissoVisto(c, c.servicoId() == null ? null : nomes.get(c.servicoId()))).toList();
	}

	@Override
	public CompromissoVisto compromisso(long id) {
		return lendo(() -> {
			Agenda agenda = agendaDoCliente();
			Compromisso c = repositorio.compromisso(id, false).filter(x -> x.agendaId() == idDa(agenda)).orElseThrow(ConsultasDaAgendaPadrao::naoEncontrado);
			return vistos(agenda, List.of(c)).getFirst();
		});
	}

	private static Instant comecoDoDia(LocalDate dia, ZoneId fuso) {
		return dia.atStartOfDay(fuso).toInstant();
	}

	@Override
	public List<CompromissoVisto> compromissos(LocalDate de, LocalDate ate, @Nullable Long recursoId, boolean comCancelados) {
		return lendo(() -> {
			Agenda agenda = agendaDoCliente();
			ZoneId fuso = ZoneId.of(agenda.fuso());
			return vistos(agenda,
					repositorio.compromissosDoPeriodo(idDa(agenda), comecoDoDia(de, fuso), comecoDoDia(ate.plusDays(1), fuso), recursoId, comCancelados));
		});
	}

	@Override
	public List<Long> recursosInativosComCompromisso() {
		return lendo(() -> repositorio.recursosInativosComOcupacaoDesde(idDa(agendaDoCliente()), relogio.instant().minus(Duration.ofDays(31))));
	}

	@Override
	public boolean conversaDaAgenda(long conversaId) {
		return lendo(() -> repositorio.conversaDeNumeroDaAgenda(idDa(agendaDoCliente()), conversaId));
	}

	@Override
	public List<CompromissoVisto> compromissosDaConversa(long conversaId) {
		return lendo(() -> {
			Agenda agenda = agendaDoCliente();
			if (!repositorio.conversaDeNumeroDaAgenda(idDa(agenda), conversaId)) {
				throw naoEncontrado();
			}
			return vistos(agenda, repositorio.compromissosFuturosDaConversa(idDa(agenda), conversaId, relogio.instant(), LIMITE_DA_CONVERSA));
		});
	}

	@Override
	public List<Bloqueio> bloqueios(LocalDate de, LocalDate ate) {
		return lendo(() -> {
			Agenda agenda = agendaDoCliente();
			ZoneId fuso = ZoneId.of(agenda.fuso());
			return repositorio.bloqueiosDoPeriodo(idDa(agenda), comecoDoDia(de, fuso), comecoDoDia(ate.plusDays(1), fuso));
		});
	}

	@Override
	public List<CompromissoVisto> previaDoBloqueio(PedidoDeBloqueio pedido) {
		return lendo(() -> {
			Agenda agenda = repositorio.agenda(pedido.agendaId()).orElseThrow(ConsultasDaAgendaPadrao::naoEncontrado);
			if (!pedido.fim().isAfter(pedido.inicio())) {
				return List.<CompromissoVisto>of();
			}
			var afetados = repositorio.compromissosDoPeriodo(idDa(agenda), pedido.inicio(), pedido.fim(), pedido.recursoId(), false);
			return vistos(agenda, afetados);
		});
	}

	// --- prévia da marcação (DAG3.4) ---

	@Override
	public Previa previa(PedidoDeMarcacao pedido, @Nullable Long compromissoMovido) {
		return lendo(() -> previaNaTransacao(pedido, compromissoMovido));
	}

	private Previa previaNaTransacao(PedidoDeMarcacao p, @Nullable Long movido) {
		Agenda agenda = repositorio.agenda(p.agendaId()).orElseThrow(ConsultasDaAgendaPadrao::naoEncontrado);
		Instant agora = relogio.instant();
		if (!p.inicio().isAfter(agora)) {
			throw new ErroDaAgenda("no_passado");
		}
		if (movido != null) {
			if (repositorio.compromisso(movido, false).filter(c -> c.agendaId() == idDa(agenda)).isEmpty()) {
				throw naoEncontrado();
			}
		}
		Instant fim;
		List<RecursoEscolhido> recursos;
		Servico servico = null;
		if (p.servicoId() == null) {
			var erros = new LinkedHashMap<String, String>();
			if (p.fim() == null || !p.fim().isAfter(p.inicio())) {
				erros.put("duracao_min", "informe a duração do compromisso");
			}
			if (p.recursos() == null || p.recursos().isEmpty()) {
				erros.put("recursos", "escolha quem atende: sem isso o compromisso não ocuparia nada");
			}
			if (!erros.isEmpty()) {
				throw new ErrosDeValidacao(erros);
			}
			fim = Objects.requireNonNull(p.fim());
			recursos = new ArrayList<>();
			for (var e : Objects.requireNonNull(p.recursos()).entrySet()) {
				Recurso r = recursoDaAgenda(agenda, e.getValue());
				if (r.tipo() != e.getKey()) {
					throw new ErroDaAgenda("recurso_invalido");
				}
				recursos.add(new RecursoEscolhido(Objects.requireNonNull(r.id()), r.tipo(), r.nome()));
			}
		}
		else {
			servico = repositorio.servico(idDa(agenda), p.servicoId()).filter(Servico::ativo).orElseThrow(ConsultasDaAgendaPadrao::naoEncontrado);
			fim = p.inicio().plusSeconds(servico.duracaoMin() * 60L);
			recursos = escolherRecursos(agenda, servico, p, fim, movido);
		}
		var ids = recursos.stream().map(RecursoEscolhido::id).toList();
		var conflitos = new ArrayList<Conflito>();
		var vistos = new LinkedHashSet<String>();
		for (RecursoEscolhido r : recursos) {
			List<Intervalo> partes = servico == null ? List.of(new Intervalo(p.inicio(), fim))
					: PartesDoServico.ocupacoes(r.tipo(), p.inicio(), servico.duracaoMin(), servico.pausaInicioMin(), servico.pausaMin());
			for (Intervalo parte : partes) {
				for (Conflito c : repositorio.conflitos(List.of(r.id()), parte.inicio(), parte.fim(), movido)) {
					if (vistos.add(c.compromissoId() + "/" + c.recursoNome())) {
						conflitos.add(c);
					}
				}
			}
		}
		return new Previa(fim, recursos, conflitos, avisos(agenda, ids, new Intervalo(p.inicio(), fim)));
	}

	private Recurso recursoDaAgenda(Agenda agenda, long recursoId) {
		Recurso r = repositorio.recurso(recursoId).orElseThrow(() -> new ErroDaAgenda("recurso_invalido"));
		if (r.agendaId() != idDa(agenda) || !r.ativo()) {
			throw new ErroDaAgenda("recurso_invalido");
		}
		return r;
	}

	/** Completa "qualquer" pela mesma regra de marcar (a equipe: sem regras de oferta); ocupado não recusa: a prévia mostra o conflito. */
	private List<RecursoEscolhido> escolherRecursos(Agenda agenda, Servico servico, PedidoDeMarcacao p, Instant fim, @Nullable Long movido) {
		var montado = retratos.montar(agenda, servico, p.inicio(), fim, movido);
		if (montado.faltaRecurso()) {
			throw new ErroDaAgenda("recurso_invalido");
		}
		var fixos = new EnumMap<Tipo, Long>(Tipo.class);
		if (p.recursos() != null) {
			for (var e : p.recursos().entrySet()) {
				Recurso r = recursoDaAgenda(agenda, e.getValue());
				if (r.tipo() != e.getKey() || montado.retrato().recursos().stream().noneMatch(rec -> Objects.equals(rec.id(), r.id()))) {
					throw new ErroDaAgenda("recurso_invalido");
				}
				fixos.put(r.tipo(), r.id());
			}
		}
		var calculo = montado.calculo();
		var livres = calculo.escolher(p.inicio(), fixos, null, false, false);
		var escolha = livres.isPresent() ? livres : calculo.escolher(p.inicio(), fixos, null, false, true);
		return escolha.orElseThrow(() -> new ErroDaAgenda("recurso_invalido")).stream().map(r -> new RecursoEscolhido(r.id(), r.tipo(), r.nome())).toList();
	}

	private Set<Aviso> avisos(Agenda agenda, List<Long> recursoIds, Intervalo total) {
		var avisos = EnumSet.noneOf(Aviso.class);
		ZoneId fuso = ZoneId.of(agenda.fuso());
		if (!Expediente.de(agenda.expedienteJson(), fuso).cabe(total)) {
			avisos.add(Aviso.FORA_DO_EXPEDIENTE);
		}
		for (var b : repositorio.bloqueios(idDa(agenda), total.inicio(), total.fim())) {
			if (b.recursoId() == null || recursoIds.contains(b.recursoId())) {
				avisos.add(Aviso.EM_BLOQUEIO);
			}
		}
		for (long id : recursoIds) {
			Recurso r = repositorio.recurso(id).orElseThrow(() -> new ErroDaAgenda("recurso_invalido"));
			if (r.expedienteJson() != null && !Expediente.de(r.expedienteJson(), fuso).cabe(total)) {
				avisos.add(Aviso.FORA_DO_EXPEDIENTE_DE_QUEM_ATENDE);
			}
		}
		return avisos;
	}

	// --- hoje (DAG3.13) ---

	@Override
	public ResumoDeHoje hoje() {
		return lendo(() -> {
			Agenda agenda = agendaDoCliente();
			ZoneId fuso = ZoneId.of(agenda.fuso());
			Instant agora = relogio.instant();
			LocalDate hoje = agora.atZone(fuso).toLocalDate();
			Instant de = comecoDoDia(hoje, fuso);
			Instant ate = comecoDoDia(hoje.plusDays(1), fuso);
			// "do dia" = começa hoje no fuso da agenda
			var doDia = repositorio.compromissosDoPeriodo(idDa(agenda), de, ate, null, false).stream().filter(c -> !c.inicio().isBefore(de)).toList();
			int confirmados = (int) doDia.stream().filter(c -> c.situacao() == Situacao.CONFIRMADO || c.situacao() == Situacao.ATENDIDO).count();
			int semConfirmacao = (int) doDia.stream().filter(c -> c.situacao() == Situacao.MARCADO).count();
			var pendentes = vistos(agenda, repositorio.pendentesFuturos(idDa(agenda), agora, LIMITE_DOS_PENDENTES)).stream()
					.map(v -> new ResumoDeHoje.Pendente(v.compromisso().id(), v.compromisso().inicio(), v.compromisso().contatoNome(), v.servicoNome()))
					.toList();
			int pelaIa = (int) repositorio.contarCriadosPelaIa(idDa(agenda), agora.minus(JANELA_DA_IA));
			return new ResumoDeHoje(hoje, agenda.ativa(), doDia.size(), confirmados, semConfirmacao,
					(int) repositorio.contarPendentesFuturos(idDa(agenda), agora), pendentes, pelaIa);
		});
	}

	// --- para a IA (AG4) ---

	@Override
	public List<ServicoParaIa> servicosParaIa() {
		return lendo(() -> {
			long id = idDa(agendaDoCliente());
			Map<Long, String> profissionais = new java.util.HashMap<>();
			for (Recurso r : repositorio.recursosDaAgenda(id)) {
				if (r.ativo() && r.tipo() == Tipo.PROFISSIONAL) {
					profissionais.put(r.id(), r.nome());
				}
			}
			var saida = new ArrayList<ServicoParaIa>();
			for (Servico s : repositorio.servicosAtivos(id)) {
				var ids = s.recursoIds().stream().filter(profissionais::containsKey).toList();
				var quem = ids.stream().map(profissionais::get).filter(Objects::nonNull).toList();
				saida.add(new ServicoParaIa(Objects.requireNonNull(s.id()), s.nome(), s.duracaoMin(), s.iaPodeMarcar(), s.notaParaIa(), quem, ids));
			}
			return saida;
		});
	}

	@Override
	public Set<LocalDate> diasSemExpediente(LocalDate de, LocalDate ate) {
		return lendo(() -> {
			Agenda agenda = agendaDoCliente();
			var expediente = Expediente.de(agenda.expedienteJson(), ZoneId.of(agenda.fuso()));
			var sem = new LinkedHashSet<LocalDate>();
			for (LocalDate dia = de; !dia.isAfter(ate); dia = dia.plusDays(1)) {
				if (expediente.faixasDoDia(dia).isEmpty()) {
					sem.add(dia);
				}
			}
			return sem;
		});
	}

	@Override
	public List<VaoLivre> vaosLivres(LocalDate dia) {
		VisaoDaConfiguracao visao = configuracao();
		Agenda agenda = visao.agenda();
		ZoneId fuso = ZoneId.of(agenda.fuso());
		int minimo = visao.servicos().stream().filter(s -> s.servico().ativo()).mapToInt(s -> s.servico().duracaoMin()).min().orElse(30);
		Instant agora = relogio.instant();
		List<CompromissoVisto> compromissos = compromissos(dia, dia, null, false);
		List<Bloqueio> bloqueios = bloqueios(dia, dia);
		var saida = new ArrayList<VaoLivre>();
		for (RecursoComUso r : visao.recursos()) {
			Recurso recurso = r.recurso();
			if (!recurso.ativo() || recurso.tipo() != Tipo.PROFISSIONAL) {
				continue;
			}
			String json = recurso.expedienteJson() == null ? agenda.expedienteJson() : recurso.expedienteJson();
			var ocupados = new ArrayList<Intervalo>();
			for (CompromissoVisto v : compromissos) {
				Compromisso c = v.compromisso();
				if (c.recursos().stream().anyMatch(x -> x.id() == recurso.idGravado()) && c.fim().isAfter(c.inicio())) {
					ocupados.add(new Intervalo(c.inicio(), c.fim()));
				}
			}
			for (Bloqueio b : bloqueios) {
				if ((b.recursoId() == null || b.recursoId() == recurso.idGravado()) && b.fim().isAfter(b.inicio())) {
					ocupados.add(new Intervalo(b.inicio(), b.fim()));
				}
			}
			ocupados.sort(java.util.Comparator.comparing(Intervalo::inicio));
			for (Intervalo faixa : Expediente.de(json, fuso).faixasDoDia(dia)) {
				Instant cursor = faixa.inicio().isBefore(agora) ? agora : faixa.inicio();
				for (Intervalo o : ocupados) {
					if (!o.fim().isAfter(cursor) || !o.inicio().isBefore(faixa.fim())) {
						continue;
					}
					adicionarVao(saida, cursor, o.inicio(), minimo, recurso);
					if (o.fim().isAfter(cursor)) {
						cursor = o.fim();
					}
				}
				adicionarVao(saida, cursor, faixa.fim(), minimo, recurso);
			}
		}
		saida.sort(java.util.Comparator.comparing(VaoLivre::inicio).thenComparing(VaoLivre::recursoNome));
		return saida;
	}

	private static void adicionarVao(List<VaoLivre> saida, Instant de, Instant ate, int minimoMin, Recurso recurso) {
		if (ate.isAfter(de) && Duration.between(de, ate).toMinutes() >= minimoMin) {
			saida.add(new VaoLivre(de, ate, recurso.idGravado(), recurso.nome()));
		}
	}

	@Override
	public int faltasDaConversa(long conversaId, Instant desde) {
		return lendo(() -> repositorio.faltasDaConversa(conversaId, desde));
	}

	@Override
	public Map<Long, Integer> faltasPorConversa(java.util.Collection<Long> conversaIds, Instant desde) {
		return lendo(() -> repositorio.faltasPorConversa(conversaIds, desde));
	}

	@Override
	public int recuperadosPelaEspera(LocalDate de, LocalDate ate) {
		return lendo(() -> {
			ZoneId fuso = ZoneId.of(agendaDoCliente().fuso());
			return espera.recuperadosPelaEspera(comecoDoDia(de, fuso), comecoDoDia(ate.plusDays(1), fuso));
		});
	}

	@Override
	public List<Long> numerosDaAgenda(long agendaId) {
		return lendo(() -> repositorio.numerosDaAgenda(agendaId));
	}

	@Override
	public List<Compromisso> paraConfirmar(long agendaId, LocalDate dia) {
		return lendo(() -> {
			ZoneId fuso = ZoneId.of(agendaDaId(agendaId).fuso());
			return repositorio.paraConfirmar(agendaId, comecoDoDia(dia, fuso), comecoDoDia(dia.plusDays(1), fuso));
		});
	}

	@Override
	public List<Compromisso> paraLembrar(long agendaId, Instant de, Instant ate) {
		return lendo(() -> repositorio.paraLembrar(agendaId, de, ate));
	}

	@Override
	public List<CompromissoVisto> semConfirmacao(long agendaId, LocalDate dia) {
		return lendo(() -> {
			Agenda agenda = agendaDaId(agendaId);
			ZoneId fuso = ZoneId.of(agenda.fuso());
			return vistos(agenda, repositorio.semConfirmacao(agendaId, comecoDoDia(dia, fuso), comecoDoDia(dia.plusDays(1), fuso)));
		});
	}

	@Override
	public List<ConfirmacaoPulada> confirmacoesPuladas(long agendaId, long numeroId, LocalDate dia, Instant inicioApos) {
		return lendo(() -> {
			Agenda agenda = agendaDaId(agendaId);
			ZoneId fuso = ZoneId.of(agenda.fuso());
			var puladas = repositorio.confirmacoesPuladas(agendaId, numeroId, comecoDoDia(dia, fuso), comecoDoDia(dia.plusDays(1), fuso), inicioApos);
			var vistos = vistos(agenda, puladas.stream().map(p -> p.compromisso()).toList());
			var saida = new java.util.ArrayList<ConfirmacaoPulada>();
			for (int i = 0; i < vistos.size(); i++) {
				saida.add(new ConfirmacaoPulada(vistos.get(i), puladas.get(i).motivo()));
			}
			return saida;
		});
	}

	@Override
	public Map<Long, Instant> confirmacoesPedidas(java.util.Collection<Long> compromissoIds) {
		return lendo(() -> repositorio.confirmacoesPedidas(compromissoIds));
	}

	@Override
	public RelatorioDeFaltas faltas(long agendaId, LocalDate de, LocalDate ate) {
		return lendo(() -> {
			Agenda agenda = agendaDaId(agendaId);
			ZoneId fuso = ZoneId.of(agenda.fuso());
			var linhas = repositorio.faltasPorServico(agendaId, comecoDoDia(de, fuso), comecoDoDia(ate.plusDays(1), fuso), relogio.instant());
			Map<Long, String> nomes = repositorio.nomesDosServicos(agendaId);
			return CalculoDeFaltas.montar(de, ate, linhas, nomes);
		});
	}

	private Agenda agendaDaId(long agendaId) {
		return repositorio.agenda(agendaId).orElseThrow(ConsultasDaAgendaPadrao::naoEncontrado);
	}

	@Override
	public String textoDoHorario(Instant inicio, @Nullable String profissional) {
		return lendo(() -> {
			Agenda agenda = agendaDoCliente();
			return TextoDaOpcao.de(inicio, ZoneId.of(agenda.fuso()), profissional, (int) repositorio.contarProfissionaisAtivos(idDa(agenda)));
		});
	}

	@Override
	public @Nullable String profissionalParaOTexto(Compromisso compromisso) {
		String profissional = compromisso.recursos().stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).map(RecursoEscolhido::nome).findFirst().orElse(null);
		if (profissional == null) {
			return null;
		}
		return lendo(() -> repositorio.contarProfissionaisAtivos(compromisso.agendaId()) > 1 ? java.util.Optional.of(profissional)
				: java.util.Optional.<String>empty()).orElse(null);
	}

	@Override
	public String textoDoCompromisso(Compromisso compromisso) {
		String profissional = compromisso.recursos().stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).map(RecursoEscolhido::nome).findFirst().orElse(null);
		return textoDoHorario(compromisso.inicio(), profissional);
	}
}
