package br.com.confirmia.assistente.agenda.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoMudou;
import br.com.confirmia.assistente.agenda.ConsultaDeHorarios;
import br.com.confirmia.assistente.agenda.ContatoDaConversa;
import br.com.confirmia.assistente.agenda.ContatosParaAAgenda;
import br.com.confirmia.assistente.agenda.Entrada;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.FiltroDaOferta;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.MotorDeHorarios;
import br.com.confirmia.assistente.agenda.Oferta;
import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeEspera;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.PropriedadesDaEspera;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.ResultadoDaOferta;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.SituacaoDaEspera;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.Vaga;
import br.com.confirmia.assistente.agenda.domain.PreferenciaDaEspera;
import br.com.confirmia.assistente.agenda.infra.PreferenciaEmJson;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaEspera;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A lista de espera sobre o banco (AG6). A oferta é um compromisso pendente criado pelas mesmas {@link OperacoesDaAgenda} (DG6.1): o horário fica ocupado no banco enquanto ela vale, e a
 * restrição de exclusão impede duas ofertas do mesmo horário sem trava nova. A entrada é reivindicada de {@code ativa} para {@code ofertada} por um {@code UPDATE} condicional (só uma chamada
 * leva), a chave {@code espera:<entrada>:<início>} do pendente e a reserva do envio tornam cada oferta única. Estado só no banco: a queda no meio deixa a vaga na fila e a {@link #reconciliar}
 * desfaz o que ficou pela metade.
 */
@Component
@NoPerfilAtendimento
@EnableConfigurationProperties(PropriedadesDaEspera.class)
public class ListaDeEsperaPadrao implements ListaDeEspera {

	private static final Logger log = LoggerFactory.getLogger(ListaDeEsperaPadrao.class);
	private static final java.util.concurrent.ExecutorService EXECUTOR = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();
	/** Quantos horários o motor devolve por consulta: o bastante para achar um que combine com a preferência dentro de uma vaga. */
	static final int OPCOES_POR_CONSULTA = 24;
	/** A oferta cujo envio não foi reservado até aqui perdeu a mensagem (queda): o pendente é cancelado, nunca fica segurando o horário. */
	static final Duration OFERTA_SEM_ENVIO = Duration.ofMinutes(5);

	private final RepositorioDaAgenda repositorio;
	private final RepositorioDaEspera espera;
	private final PortaoDaAgenda portao;
	private final MotorDeHorarios motor;
	private final OperacoesDaAgenda operacoes;
	private final ContatosParaAAgenda contatos;
	private final TransactionTemplate transacao;
	private final TransactionTemplate transacaoNova;
	private final Clock relogio;
	private final PropriedadesDaEspera propriedades;

	public ListaDeEsperaPadrao(RepositorioDaAgenda repositorio, RepositorioDaEspera espera, PortaoDaAgenda portao, MotorDeHorarios motor,
			OperacoesDaAgenda operacoes,
			ContatosParaAAgenda contatos, TransactionTemplate transacao, Clock relogio, PropriedadesDaEspera propriedades) {
		this.repositorio = repositorio;
		this.espera = espera;
		this.portao = portao;
		this.motor = motor;
		this.operacoes = operacoes;
		this.contatos = contatos;
		this.transacao = transacao;
		this.transacaoNova = new TransactionTemplate(Objects.requireNonNull(transacao.getTransactionManager()));
		this.transacaoNova.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.relogio = relogio;
		this.propriedades = propriedades;
	}

	private static ErroDaAgenda naoEncontrado() {
		return new ErroDaAgenda("nao_encontrado");
	}

	// --- entrar e sair ---

	@Override
	public Entrada entrar(PedidoDeEspera pedido) {
		portao.exigir();
		long id;
		try {
			id = Objects.requireNonNull(transacao.execute(status -> entrarNaTransacao(pedido)));
		}
		catch (DuplicateKeyException jaNaLista) {
			throw new ErroDaAgenda("ja_na_lista");
		}
		return Objects.requireNonNull(transacao.execute(status -> espera.entrada(id).orElseThrow()));
	}

	private long entrarNaTransacao(PedidoDeEspera p) {
		Instant agora = relogio.instant();
		Agenda agenda = repositorio.agenda(p.agendaId()).orElseThrow(ListaDeEsperaPadrao::naoEncontrado);
		if (!agenda.listaDeEspera()) {
			throw new ErroDaAgenda("lista_de_espera_desligada");
		}
		Servico servico = repositorio.servico(agenda.idGravado(), p.servicoId()).filter(Servico::ativo).orElseThrow(ListaDeEsperaPadrao::naoEncontrado);
		if (p.origem() == Origem.IA && !servico.iaPodeMarcar()) {
			throw new ErroDaAgenda("servico_nao_marcavel_pela_ia");
		}
		if (p.origem() == Origem.SISTEMA) {
			throw new IllegalArgumentException("o sistema não entra na lista de espera");
		}
		Long recursoId = p.recursoId();
		if (recursoId != null) {
			Recurso r = repositorio.recurso(recursoId).orElseThrow(() -> new ErroDaAgenda("recurso_invalido"));
			var listados = repositorio.recursoIdsDoServico(Objects.requireNonNull(servico.id()));
			// como o motor (RetratosDaAgenda.montar): sem recursos listados, qualquer profissional ativo da agenda atende o serviço
			boolean atende = listados.isEmpty() ? r.tipo() == Tipo.PROFISSIONAL : listados.contains(recursoId);
			if (r.agendaId() != agenda.idGravado() || !r.ativo() || !atende) {
				throw new ErroDaAgenda("recurso_invalido");
			}
		}
		if (!repositorio.conversaExiste(p.conversaId())) {
			throw naoEncontrado();
		}
		LocalDate validoAte = agora.atZone(ZoneId.of(agenda.fuso())).toLocalDate().plusDays(propriedades.validadeDias());
		String preferencia = PreferenciaEmJson.escrever(new PreferenciaDaEspera(p.dias(), p.periodos()));
		return espera.inserirEntrada(agenda.idGravado(), p.conversaId(), Objects.requireNonNull(servico.id()), recursoId, preferencia, validoAte, p.origem(),
				agora);
	}

	@Override
	public void sair(long esperaId, Autor autor) {
		portao.exigir();
		Entrada e = Objects.requireNonNull(transacao.execute(status -> espera.entrada(esperaId))).filter(x -> x.situacao().aberta())
				.orElseThrow(ListaDeEsperaPadrao::naoEncontrado);
		Long compromissoId = e.compromissoId();
		if (e.situacao() == SituacaoDaEspera.OFERTADA && compromissoId != null) {
			try {
				// a oferta em aberto volta a quem esperava: o pendente sai e o horário abre; só se ainda é pendente (sob o lock da linha), nunca o que a pessoa já aceitou
				operacoes.cancelarSePendente(compromissoId, autor);
			}
			catch (ErroDaAgenda jaNaoEPendente) {
				var atual = Objects.requireNonNull(transacao.execute(status -> repositorio.compromisso(compromissoId, false))).map(Compromisso::situacao)
						.orElse(null);
				if (atual == Situacao.MARCADO || atual == Situacao.CONFIRMADO) {
					// o "sim" chegou antes: o horário é dela; sair não desfaz (409 transicao_invalida no painel; a entrada vira atendida pelo aceite ou pela conferência)
					throw new ErroDaAgenda("transicao_invalida");
				}
				log.info("Agenda: oferta {} da entrada {} já não era pendente ao sair ({})", compromissoId, esperaId, jaNaoEPendente.codigo());
			}
		}
		espera.encerrar(esperaId, SituacaoDaEspera.SAIU);
	}

	@Override
	public Optional<Entrada> daConversa(long conversaId, long servicoId) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> espera.entradaAbertaDaConversa(conversaId, servicoId)));
	}

	@Override
	public List<Entrada> ativas(long agendaId) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> espera.entradasAbertas(agendaId)));
	}

	@Override
	public List<Vaga> vagasPendentes(int limite) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> espera.vagasPendentes(limite)));
	}

	@Override
	public int descartarVagas(Instant agora) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> espera.descartarVagasPendentes(agora)));
	}

	// --- ofertar ---

	@Override
	public ResultadoDaOferta ofertar(long vagaId, Instant agora, FiltroDaOferta filtro) {
		portao.exigir();
		Vaga vaga = Objects.requireNonNull(transacao.execute(status -> espera.vagaPendente(vagaId))).orElse(null);
		if (vaga == null) {
			return ResultadoDaOferta.nenhuma();
		}
		Agenda agenda = Objects.requireNonNull(transacao.execute(status -> repositorio.agenda(vaga.agendaId()))).orElse(null);
		if (agenda == null || !agenda.listaDeEspera()) {
			processada(vaga, agora);
			return ResultadoDaOferta.nenhuma();
		}
		ZoneId fuso = ZoneId.of(agenda.fuso());
		LocalDate hoje = agora.atZone(fuso).toLocalDate();
		Instant minimo = agora.plus(Duration.ofMinutes(propriedades.antecedenciaMin()));
		Instant horizonte = hoje.plusDays(agenda.horizonteDias()).atStartOfDay(fuso).toInstant();
		if (!vaga.fim().isAfter(minimo) || !vaga.inicio().isBefore(horizonte)) {
			// fora do alcance (menos de 2 h, ou além do horizonte): a vaga é descartada
			processada(vaga, agora);
			return ResultadoDaOferta.nenhuma();
		}
		Instant de = vaga.inicio().isAfter(minimo) ? vaga.inicio() : minimo;
		boolean adiada = false;
		for (Entrada e : Objects.requireNonNull(transacao.execute(status -> espera.candidatas(vaga.agendaId(), hoje)))) {
			if (Boolean.TRUE.equals(transacao.execute(status -> espera.temFuturoDoServico(e.conversaId(), e.servicoId(), agora)))) {
				// a conversa já tem o serviço marcado: a entrada cumpriu o que queria (DG6.3 e DG6.6)
				espera.encerrar(e.id(), SituacaoDaEspera.ATENDIDA);
				continue;
			}
			var decisao = filtro.decidir(e);
			if (decisao == FiltroDaOferta.Decisao.PULAR) {
				continue;
			}
			if (decisao == FiltroDaOferta.Decisao.ESPERAR) {
				// DG6.4: a primeira da ordem de chegada a quem a vaga serve espera a vez do número dela; a vaga não pula para a próxima por causa do número (só por inelegibilidade)
				if (!opcoesQueServem(e, agenda, vaga, de, minimo, fuso).isEmpty()) {
					return new ResultadoDaOferta(Optional.empty(), true);
				}
				continue;
			}
			Oferta oferta = ofertarA(e, agenda, vaga, de, minimo, fuso, agora);
			if (oferta != null) {
				return new ResultadoDaOferta(Optional.of(oferta), adiada);
			}
		}
		if (!adiada) {
			processada(vaga, agora);
		}
		return new ResultadoDaOferta(Optional.empty(), adiada);
	}

	private void processada(Vaga vaga, Instant agora) {
		espera.marcarVagaProcessada(vaga.id(), agora);
	}

	/** Tenta ofertar um horário da vaga à entrada: o primeiro que combina com a preferência e que o banco deixa tomar. */
	private @Nullable Oferta ofertarA(Entrada e, Agenda agenda, Vaga vaga, Instant de, Instant minimo, ZoneId fuso, Instant agora) {
		for (Opcao o : opcoesQueServem(e, agenda, vaga, de, minimo, fuso)) {
			Tentativa t = tentar(e, o, agenda, agora);
			if (t.oferta() != null) {
				return t.oferta();
			}
			if (t.proximaEntrada()) {
				return null;
			}
		}
		return null;
	}

	/**
	 * Os horários da vaga que servem à entrada: o atendimento cabe inteiro na vaga (um horário deslocado que também está livre não é o que se liberou), está a mais de 2 h, combina com a
	 * preferência e a entrada ainda não recebeu oferta para aquele início.
	 */
	private List<Opcao> opcoesQueServem(Entrada e, Agenda agenda, Vaga vaga, Instant de, Instant minimo, ZoneId fuso) {
		List<Opcao> opcoes;
		try {
			opcoes = motor.horariosLivres(
					new ConsultaDeHorarios(agenda.idGravado(), e.servicoId(), de, vaga.fim(), null, null, OPCOES_POR_CONSULTA, e.recursoId(), null));
		}
		catch (ErroDaAgenda semServico) {
			return List.of();
		}
		var preferencia = new PreferenciaDaEspera(e.dias(), e.periodos());
		Duration duracao = Duration.ofMinutes(
				Objects.requireNonNull(transacao.execute(status -> repositorio.servico(agenda.idGravado(), e.servicoId()))).map(Servico::duracaoMin).orElse(0));
		return opcoes.stream()
				.filter(o -> !o.inicio().plus(duracao).isAfter(vaga.fim()) && !o.inicio().isBefore(minimo) && preferencia.combina(o.inicio(), fuso)
						&& !Boolean.TRUE.equals(transacao.execute(status -> espera.ofertaJaReservada(e.id(), o.inicio()))))
				.toList();
	}

	private record Tentativa(@Nullable Oferta oferta, boolean proximaEntrada) {
	}

	private Tentativa tentar(Entrada e, Opcao o, Agenda agenda, Instant agora) {
		Instant ate = agora.plus(Duration.ofMinutes(propriedades.prazoMin()));
		if (!espera.reivindicar(e.id(), o.inicio(), ate)) {
			// outra volta levou a entrada
			return new Tentativa(null, true);
		}
		Optional<ContatoDaConversa> contato = contatos.daConversa(e.conversaId());
		if (contato.isEmpty()) {
			espera.liberarReivindicacao(e.id());
			return new Tentativa(null, true);
		}
		var recursos = new EnumMap<Tipo, Long>(Tipo.class);
		o.recursos().forEach(r -> recursos.put(r.tipo(), r.id()));
		var pedido = new PedidoDeMarcacao(agenda.idGravado(), e.servicoId(), null, o.inicio(), null, recursos,
				new PedidoDeMarcacao.Contato(e.conversaId(), contato.get().nome(), contato.get().telefone()), Origem.IA, false, true, "",
				PREFIXO_DA_OFERTA + e.id() + ":" + o.inicio(), Autor.ia());
		Compromisso c;
		try {
			c = operacoes.marcar(pedido);
		}
		catch (ErroDaAgenda erro) {
			espera.liberarReivindicacao(e.id());
			boolean outroHorario = "horario_ocupado".equals(erro.codigo()) || "fora_da_oferta".equals(erro.codigo());
			return new Tentativa(null, !outroHorario);
		}
		catch (RuntimeException falha) {
			espera.liberarReivindicacao(e.id());
			throw falha;
		}
		if (c.situacao() != Situacao.PENDENTE) {
			// a chave já tinha um compromisso que não é mais pendente (a oferta daquele início foi cancelada): não se reaproveita
			espera.liberarReivindicacao(e.id());
			return new Tentativa(null, false);
		}
		transacao.executeWithoutResult(status -> {
			// o pendente da oferta vale pelo prazo da lista de espera, não pelo da agenda
			repositorio.atualizarSituacao(c.id(), Situacao.PENDENTE, ate, agora);
			espera.ligarOferta(e.id(), c.id());
		});
		return new Tentativa(new Oferta(e.id(), c.id(), agenda.idGravado(), e.conversaId(), e.servicoId(), c.inicio(), ate, c.recursos()), false);
	}

	// --- o fim da entrada ---

	@Override
	public int vencerEntradas(LocalDate hoje) {
		portao.exigir();
		return espera.vencer(hoje);
	}

	@Override
	public int reconciliar(Instant agora) {
		portao.exigir();
		int mudou = 0;
		// primeiro a oferta que ficou sem mensagem (cancela o pendente), depois a conferência das entradas, que devolve a ativa a que perdeu o pendente
		for (long[] semEnvio : espera.ofertasSemEnvio(agora.minus(OFERTA_SEM_ENVIO))) {
			try {
				operacoes.cancelar(semEnvio[1], Autor.sistema());
				mudou++;
			}
			catch (ErroDaAgenda jaNaoEPendente) {
				log.info("Agenda: oferta {} sem envio já não era pendente ({})", semEnvio[1], jaNaoEPendente.codigo());
			}
		}
		return mudou + reconciliarEntradas(agora);
	}

	private int reconciliarEntradas(Instant agora) {
		return espera.voltarAsComOfertaCancelada() + espera.atenderAsComOfertaMarcada() + espera.voltarAsSemPendenteVencidas(agora)
				+ espera.atenderAsMarcadasPorOutroCaminho();
	}

	/**
	 * Depois do commit de uma operação da agenda: a oferta que virou marcado ou foi cancelada, e a conversa que marcou o serviço por outro caminho, acertam a entrada na hora (DG6.6). Numa thread
	 * à parte e numa transação própria: o evento sai no afterCommit, com a conexão de quem gravou ainda presa (e possivelmente sob o lock da conversa). A volta de 60 s repete a conferência.
	 */
	@EventListener
	void aoMudar(CompromissoMudou mudou) {
		try {
			EXECUTOR.execute(ContextoDoCliente.propagar(() -> {
				try {
					// sem ninguém esperando não há o que conferir (a pergunta toca uma tabela só)
					if (portao.valeParaCliente() && Boolean.TRUE.equals(transacao.execute(status -> espera.haEntradaAberta()))) {
						transacaoNova.executeWithoutResult(status -> reconciliarEntradas(relogio.instant()));
					}
				}
				catch (java.util.concurrent.CancellationException parando) {
					throw parando;
				}
				catch (RuntimeException falha) {
					log.error("Agenda: entrada da lista de espera não conferida depois do compromisso {} ({})", mudou.compromissoId(),
							falha.getClass().getSimpleName());
				}
			}));
		}
		catch (RuntimeException falha) {
			log.error("Agenda: conferência da lista de espera não despachada ({})", falha.getClass().getSimpleName());
		}
	}

	// --- a resposta da pessoa ---

	@Override
	public Optional<Oferta> ofertaAberta(long conversaId, long servicoId, Instant inicio) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> {
			Entrada e = espera.entradaAbertaDaConversa(conversaId, servicoId).filter(x -> x.situacao() == SituacaoDaEspera.OFERTADA).orElse(null);
			if (e == null || e.compromissoId() == null || !inicio.equals(e.ofertadoInicio())) {
				return Optional.<Oferta>empty();
			}
			Compromisso c = repositorio.compromisso(e.compromissoId(), false).orElse(null);
			if (c == null || c.situacao() != Situacao.PENDENTE || c.pendenteAte() == null || !c.pendenteAte().isAfter(relogio.instant())) {
				return Optional.<Oferta>empty();
			}
			return Optional.of(new Oferta(e.id(), c.id(), e.agendaId(), e.conversaId(), e.servicoId(), c.inicio(), c.pendenteAte(), c.recursos()));
		}));
	}

	@Override
	public Compromisso aceitar(Oferta oferta, boolean sugere, Autor autor) {
		portao.exigir();
		if (!sugere) {
			Compromisso aprovado;
			try {
				aprovado = operacoes.aprovar(oferta.compromissoId(), autor);
			}
			catch (ErroDaAgenda naoEraMaisPendente) {
				// a oferta venceu (ou a equipe a cancelou) entre a leitura e o aceite: o horário pode já ser de outro; quem responde recebe as alternativas do motor
				if ("transicao_invalida".equals(naoEraMaisPendente.codigo()) || "nao_encontrado".equals(naoEraMaisPendente.codigo())) {
					throw new ErroDaAgenda("horario_ocupado");
				}
				throw naoEraMaisPendente;
			}
			espera.encerrar(oferta.esperaId(), SituacaoDaEspera.ATENDIDA);
			return aprovado;
		}
		// em sugere o pendente fica à espera da equipe, pelo prazo da agenda (não mais pelo da oferta)
		return Objects.requireNonNull(transacao.execute(status -> {
			Instant agora = relogio.instant();
			Agenda agenda = repositorio.agenda(oferta.agendaId()).orElseThrow(ListaDeEsperaPadrao::naoEncontrado);
			Instant ate = agora.plus(Duration.ofMinutes(agenda.pendenteValidadeMin()));
			if (!repositorio.renovarPendente(oferta.compromissoId(), ate, agora)) {
				// já não é pendente (expirou, a equipe cancelou ou a entrada saiu): sem ocupação, não se ressuscita; o horário pode ser de outro
				throw new ErroDaAgenda("horario_ocupado");
			}
			espera.prolongarOferta(oferta.esperaId(), ate);
			return repositorio.compromisso(oferta.compromissoId(), false).orElseThrow(ListaDeEsperaPadrao::naoEncontrado);
		}));
	}

	@Override
	public Map<Long, Instant> ofertasDaConversa(long conversaId) {
		portao.exigir();
		return Objects.requireNonNull(transacao.execute(status -> espera.ofertasDaConversa(conversaId)));
	}

	@Override
	public void desfazerOferta(Oferta oferta) {
		portao.exigir();
		try {
			operacoes.cancelar(oferta.compromissoId(), Autor.sistema());
		}
		catch (ErroDaAgenda jaNaoEPendente) {
			log.info("Agenda: oferta {} já não era pendente ao desfazer ({})", oferta.compromissoId(), jaNaoEPendente.codigo());
		}
		espera.voltarAAtiva(oferta.esperaId());
	}

	// --- o envio da mensagem da oferta ---

	@Override
	public Optional<Long> reservarEnvio(Oferta oferta, long numeroId) {
		return espera.reservarEnvioDaOferta(oferta.esperaId(), numeroId, oferta.inicio(), relogio.instant());
	}

	@Override
	public void concluirEnvio(long reservaId, String estado, @Nullable String waMsgId) {
		espera.concluirEnvioDaOferta(reservaId, estado, waMsgId, relogio.instant());
	}

	@Override
	public int marcarEnviosIncertos(@Nullable Instant antes) {
		return espera.marcarOfertasIncertas(antes);
	}
}
