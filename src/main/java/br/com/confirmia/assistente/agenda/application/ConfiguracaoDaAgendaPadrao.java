package br.com.confirmia.assistente.agenda.application;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.ConfiguracaoDaAgenda;
import br.com.confirmia.assistente.agenda.DadosIniciaisDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.Expediente;
import br.com.confirmia.assistente.agenda.domain.ValidacaoDaAgenda;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.tempo.HorarioSemanal;

/**
 * A configuração da agenda (AG1, sem rota): agenda, recursos, serviços e o apontamento dos números, com as validações do Modelo e erro por campo ({@link ErrosDeValidacao}). A agenda padrão
 * (DA5) é idempotente: o índice único parcial de {@code criada_pelo_padrao} e o {@code ON CONFLICT DO NOTHING} fazem duas chamadas, ou duas threads, darem o mesmo resultado.
 */
@Component
@NoPerfilAtendimento
public class ConfiguracaoDaAgendaPadrao implements ConfiguracaoDaAgenda {

	static final String NOME_PADRAO = "Agenda";

	private final RepositorioDaAgenda repositorio;
	private final PortaoDaAgenda portao;
	private final DadosIniciaisDaAgenda dados;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final String fusoDaInstalacao;
	/** A janela de envio configurada ({@code assistente.agenda.envios.janela-*}): a hora do aviso "sem confirmação" tem de caber nela. */
	@Value("${assistente.agenda.envios.janela-inicio:08:00}")
	private String janelaInicio = "08:00";
	@Value("${assistente.agenda.envios.janela-fim:20:00}")
	private String janelaFim = "20:00";

	public ConfiguracaoDaAgendaPadrao(RepositorioDaAgenda repositorio, PortaoDaAgenda portao, DadosIniciaisDaAgenda dados, TransactionTemplate transacao,
			Clock relogio,
			@Value("${assistente.fuso:}") String fusoDaInstalacao) {
		this.repositorio = repositorio;
		this.portao = portao;
		this.dados = dados;
		this.transacao = transacao;
		this.relogio = relogio;
		this.fusoDaInstalacao = fusoDaInstalacao == null || fusoDaInstalacao.isBlank() ? relogio.getZone().getId() : fusoDaInstalacao.strip();
	}

	@Override
	public void garantirPadrao() {
		portao.exigir();
		transacao.executeWithoutResult(status -> {
			var agora = relogio.instant();
			if (repositorio.contarAgendas() == 0) {
				String horario = dados.horarioJson().orElse("{}");
				String fuso = dados.fuso().orElse(fusoDaInstalacao);
				Agenda padrao = padraoValido(horario, fuso);
				Optional<Long> criada = repositorio.inserirAgendaPadraoSeFaltar(padrao, agora);
				if (criada.isPresent()) {
					String negocio = dados.nomeDoNegocio();
					String nome = negocio.isBlank() ? NOME_PADRAO
							: negocio.substring(0, negocio.offsetByCodePoints(0, Math.min(60, negocio.codePointCount(0, negocio.length()))));
					repositorio.inserirRecurso(new Recurso(null, criada.get(), Tipo.PROFISSIONAL, nome, null, 0, true));
				}
			}
			// Com mais de uma agenda não se escolhe por ninguém (a tela de unidades é fora do escopo)
			List<Agenda> agendas = repositorio.agendas();
			if (agendas.size() == 1) {
				for (long numeroId : dados.numeros()) {
					repositorio.apontarNumeroSeLivre(numeroId, agendas.get(0).idGravado());
				}
			}
		});
	}

	/** O expediente e o fuso copiados do número; fuso estranho troca só o fuso pelo da instalação (o horário fica); se o horário também não vale, a agenda nasce com o expediente vazio. */
	private Agenda padraoValido(String horario, String fuso) {
		try {
			return validarComAJanela(novaPadrao(fuso, horario), null);
		}
		catch (ErrosDeValidacao invalido) {
			// segue com o fuso da instalação
		}
		try {
			return validarComAJanela(novaPadrao(fusoDaInstalacao, horario), null);
		}
		catch (ErrosDeValidacao invalido) {
			return validarComAJanela(novaPadrao(fusoDaInstalacao, "{}"), null);
		}
	}

	private Agenda novaPadrao(String fuso, String horario) {
		return Agenda.padrao(NOME_PADRAO, fuso, horario).comAvisoSemConfirmacaoHora(avisoPadraoNaJanela());
	}

	private java.time.LocalTime inicioDaJanela() {
		return java.time.LocalTime.parse(janelaInicio.strip());
	}

	private java.time.LocalTime fimDaJanela() {
		return java.time.LocalTime.parse(janelaFim.strip());
	}

	/** A hora do aviso "sem confirmação" de uma agenda nova: 08:30 se cabe na janela configurada; senão o início dela mais 30 min, limitado ao último minuto antes do fim. */
	String avisoPadraoNaJanela() {
		var hora = java.time.LocalTime.parse(Agenda.AVISO_SEM_CONFIRMACAO_PADRAO);
		var inicio = inicioDaJanela();
		var fim = fimDaJanela();
		if (hora.isBefore(inicio) || !hora.isBefore(fim)) {
			hora = inicio.plusMinutes(30);
			if (!hora.isBefore(fim)) {
				hora = fim.minusMinutes(1);
			}
		}
		return hora.toString();
	}

	/** Valida com a janela de envio configurada (a hora do aviso só é conferida se mudou em relação à agenda gravada, quando há). */
	private Agenda validarComAJanela(Agenda agenda, @Nullable Agenda gravada) {
		return ValidacaoDaAgenda.validar(agenda, gravada, inicioDaJanela(), fimDaJanela());
	}

	@Override
	public Agenda salvarAgenda(Agenda agenda) {
		portao.exigir();
		Agenda gravada = agenda.id() == null ? null : repositorio.agenda(agenda.id()).orElse(null);
		Agenda valida = validarComAJanela(agenda, gravada);
		return Objects.requireNonNull(transacao.execute(status -> {
			var agora = relogio.instant();
			if (valida.id() == null) {
				return valida.comAtiva(false).comId(repositorio.inserirAgenda(valida.comAtiva(false), false, agora));
			}
			Agenda atual = repositorio.agenda(valida.id()).orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			repositorio.atualizarAgenda(valida, agora);
			return valida.comAtiva(atual.ativa());
		}));
	}

	@Override
	public Recurso salvarRecurso(Recurso recurso) {
		portao.exigir();
		Recurso valido = ValidacaoDaAgenda.validar(recurso);
		return Objects.requireNonNull(transacao.execute(status -> {
			if (repositorio.agenda(valido.agendaId()).isEmpty()) {
				throw new ErroDaAgenda("nao_encontrado");
			}
			if (valido.id() == null) {
				return new Recurso(repositorio.inserirRecurso(valido), valido.agendaId(), valido.tipo(), valido.nome(), valido.expedienteJson(), valido.ordem(),
						valido.ativo());
			}
			var atual = repositorio.recurso(valido.id()).filter(r -> r.agendaId() == valido.agendaId()).orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			// DAG2.9: sem profissional ativo nenhum serviço é oferecido (DA9), então o último não sai
			if (atual.tipo() == Tipo.PROFISSIONAL && atual.ativo() && !(valido.tipo() == Tipo.PROFISSIONAL && valido.ativo())) {
				// Duas saídas simultâneas de profissionais diferentes se serializam na linha da agenda; sem a trava as duas contariam 2 e passariam
				repositorio.travarAgenda(valido.agendaId());
				if (repositorio.contarProfissionaisAtivos(valido.agendaId()) <= 1) {
					throw new ErrosDeValidacao(java.util.Map.of("ativo", "A agenda precisa de pelo menos uma pessoa que atende."));
				}
			}
			repositorio.atualizarRecurso(valido);
			return new Recurso(atual.id(), valido.agendaId(), valido.tipo(), valido.nome(), valido.expedienteJson(), valido.ordem(), valido.ativo());
		}));
	}

	@Override
	public Servico salvarServico(Servico servico) {
		portao.exigir();
		Servico valido = ValidacaoDaAgenda.validar(servico);
		return Objects.requireNonNull(transacao.execute(status -> {
			Agenda agenda = repositorio.agenda(valido.agendaId()).orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			for (long recursoId : valido.recursoIds()) {
				var recurso = repositorio.recurso(recursoId);
				if (recurso.isEmpty() || recurso.get().agendaId() != agenda.idGravado()) {
					throw new ErroDaAgenda("recurso_invalido");
				}
			}
			long id;
			if (valido.id() == null) {
				id = repositorio.inserirServico(valido);
			}
			else {
				if (repositorio.servico(agenda.idGravado(), valido.id()).isEmpty()) {
					throw new ErroDaAgenda("nao_encontrado");
				}
				repositorio.atualizarServico(valido);
				id = valido.id();
			}
			repositorio.trocarRecursosDoServico(agenda.idGravado(), id, valido.recursoIds());
			return new Servico(id, agenda.idGravado(), valido.nome(), valido.duracaoMin(), valido.pausaInicioMin(), valido.pausaMin(),
					valido.intervaloDepoisMin(),
					valido.iaPodeMarcar(),
					valido.notaParaIa(), valido.ativo(), List.copyOf(valido.recursoIds()));
		}));
	}

	@Override
	public void ativar(long agendaId) {
		portao.exigir();
		transacao.executeWithoutResult(status -> {
			Agenda agenda = repositorio.agenda(agendaId).orElseThrow(() -> new ErroDaAgenda("nao_encontrado"));
			var erros = new LinkedHashMap<String, String>();
			if (repositorio.servicosAtivos(agendaId).isEmpty()) {
				erros.put("servicos", "cadastre pelo menos um serviço ativo antes de ativar a agenda");
			}
			if (!temExpediente(agenda)) {
				erros.put("expediente", "informe pelo menos uma faixa de horário no expediente antes de ativar a agenda");
			}
			if (!erros.isEmpty()) {
				throw new ErrosDeValidacao(erros);
			}
			repositorio.definirAtiva(agendaId, true, relogio.instant());
			repositorio.marcarLigada(agendaId, relogio.instant());
		});
	}

	private static boolean temExpediente(Agenda agenda) {
		try {
			return Expediente.de(agenda.expedienteJson(), java.time.ZoneId.of(agenda.fuso())).temFaixa();
		}
		catch (HorarioSemanal.HorarioInvalido invalido) {
			return false;
		}
	}

	@Override
	public void desativar(long agendaId) {
		portao.exigir();
		transacao.executeWithoutResult(status -> {
			if (repositorio.agenda(agendaId).isEmpty()) {
				throw new ErroDaAgenda("nao_encontrado");
			}
			repositorio.definirAtiva(agendaId, false, relogio.instant());
		});
	}

	@Override
	public void apontarNumero(long numeroId, long agendaId) {
		portao.exigir();
		transacao.executeWithoutResult(status -> {
			if (repositorio.agenda(agendaId).isEmpty()) {
				throw new ErroDaAgenda("nao_encontrado");
			}
			if (!repositorio.numeroExiste(numeroId)) {
				throw new ErroDaAgenda("nao_encontrado");
			}
			repositorio.apontarNumero(numeroId, agendaId);
		});
	}
}
