package br.com.confirmia.assistente.agenda.api;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.AvisoAoContatoDaAgenda;
import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.CalendarioDaEquipe;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.Conflito;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ContatoDaConversa;
import br.com.confirmia.assistente.agenda.ContatosParaAAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeBloqueio;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.TextoDaOpcao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Operar o calendário da agenda no painel do cliente (spec AG3): marcar, mover, cancelar, aprovar, confirmar, marcar atendido ou falta, bloquear e remover bloqueio, tudo em {@code agenda}
 * (editar) e pelas mesmas {@link OperacoesDaAgenda} da IA, para o motor nunca oferecer horário ocupado. A origem é sempre {@code painel}. Com o portão fechado, 404. Datas e horas chegam no fuso da
 * agenda e saem com o deslocamento dele (DAG3.3). O horário ocupado responde 409 com os conflitos e as alternativas do motor (DAG3.4).
 */
@RestController
@NoPerfilAtendimento
class CompromissosDaAgendaController {

	private static final String BASE = "/api/cliente/agenda";
	private static final long MAIOR_ID = Long.MAX_VALUE;

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final OperacoesDaAgenda operacoes;
	private final CalendarioDaEquipe equipe;
	private final Permissoes permissoes;
	private final Clock relogio;

	CompromissosDaAgendaController(PortaoDaAgenda portao, ConsultasDaAgenda consultas, OperacoesDaAgenda operacoes, CalendarioDaEquipe equipe,
			Permissoes permissoes, Clock relogio) {
		this.portao = portao;
		this.consultas = consultas;
		this.operacoes = operacoes;
		this.equipe = equipe;
		this.permissoes = permissoes;
		this.relogio = relogio;
	}

	/** O que cada pedido precisa saber: a agenda (o fuso), quem pede e quando. */
	private record Contexto(Agenda agenda, ZoneId fuso, Sessao sessao, Autor autor) {

		long agendaId() {
			return Objects.requireNonNull(agenda.id());
		}
	}

	private Contexto contexto(HttpServletRequest requisicao) {
		portao.exigir();
		Agenda agenda = consultas.agenda();
		var sessao = (Sessao) Objects.requireNonNull(requisicao.getAttribute(Sessao.ATRIBUTO));
		// Na sessão de acesso da equipe (sem usuário) o autor fica sem id (DA13)
		return new Contexto(agenda, ZoneId.of(agenda.fuso()), sessao, new Autor(Origem.PAINEL, sessao.usuarioId()));
	}

	private CalendarioOut.CompromissoOut saida(Contexto ctx, CompromissoVisto visto) {
		Long conversaId = visto.compromisso().conversaId();
		Instant agora = relogio.instant();
		var faltas = conversaId == null ? Map.<Long, Integer>of()
				: consultas.faltasPorConversa(List.of(conversaId), agora.atZone(ctx.fuso()).minusMonths(12).toInstant());
		return CalendarioJson.compromisso(visto, ctx.fuso(), agora, faltas);
	}

	private CalendarioOut.CompromissoOut saida(Contexto ctx, long id) {
		return saida(ctx, consultas.compromisso(id));
	}

	// --- erros do domínio na borda ---

	private static RuntimeException erroDoCampo(String mensagem, Object... caminho) {
		var erros = new Erros();
		var loc = new java.util.ArrayList<Object>();
		loc.add("body");
		loc.addAll(List.of(caminho));
		erros.adicionar(loc, mensagem);
		return erros.excecao();
	}

	/**
	 * Traduz o erro do domínio para o painel: o horário ocupado leva os conflitos e as alternativas (DAG3.4), o recurso inválido vira o 422 do campo {@code recursoCampo} e a conversa inválida o 422 de
	 * {@code body.contato.conversa_id}. Os demais seguem para o tratador ({@code transicao_invalida}, {@code no_passado}, {@code nao_encontrado}).
	 */
	private static RuntimeException traduzir(ErroDaAgenda erro, ZoneId fuso, String recursoCampo) {
		return switch (erro.codigo()) {
			case "horario_ocupado" ->
				new ConflitoDeHorario(ConflitoDeHorario.corpo(erro.conflitos().stream().map(c -> CalendarioJson.conflito(c, fuso)).toList(),
						erro.alternativas().stream().map(o -> CalendarioJson.horario(o, fuso)).toList()));
			case "recurso_invalido" -> erroDoCampo("escolha só pessoas, salas ou aparelhos desta agenda", recursoCampo);
			case "conversa_invalida" -> erroDoCampo("conversa não encontrada neste atendimento", "contato", "conversa_id");
			default -> erro;
		};
	}

	// --- marcar ---

	private PedidoDeMarcacao pedido(Contexto ctx, CalendarioJson.MarcacaoIn in, PedidoDeMarcacao.Contato contato) {
		Instant fim = in.servicoId() == null ? in.inicio().plusSeconds(Objects.requireNonNull(in.duracaoMin()) * 60L) : null;
		return new PedidoDeMarcacao(ctx.agendaId(), in.servicoId(), in.servicoId() == null ? in.titulo() : null, in.inicio(), fim, in.recursos(), contato,
				Origem.PAINEL, in.encaixe(),
				false, in.observacao(), null, ctx.autor());
	}

	@PostMapping(BASE + "/compromissos/previa")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	@ComCorpoJson
	Object previa(HttpServletRequest requisicao) {
		Contexto ctx = contexto(requisicao);
		var erros = new Erros();
		var in = CalendarioJson.lerMarcacao(requisicao, ctx.fuso(), true, erros);
		erros.lancarSeHouver();
		var marcacao = Objects.requireNonNull(in);
		// A prévia não grava nem lê a conversa: o contato não entra na conta
		var contato = new PedidoDeMarcacao.Contato(marcacao.contato().conversaId(), marcacao.contato().nome() == null ? "-" : marcacao.contato().nome(),
				marcacao.contato().telefone());
		try {
			return CalendarioJson.previa(consultas.previa(pedido(ctx, marcacao, contato), marcacao.compromissoId()), ctx.fuso());
		}
		catch (ErroDaAgenda erro) {
			throw traduzir(erro, ctx.fuso(), "recursos");
		}
	}

	@PostMapping(BASE + "/compromissos")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Object> marcar(HttpServletRequest requisicao) {
		Contexto ctx = contexto(requisicao);
		var erros = new Erros();
		var in = CalendarioJson.lerMarcacao(requisicao, ctx.fuso(), false, erros);
		erros.lancarSeHouver();
		var marcacao = Objects.requireNonNull(in);
		// Com a conversa, o nome em branco vale o da conversa e o telefone é o dela (o caso de uso resolve); o contato novo já traz o nome
		var contato = new PedidoDeMarcacao.Contato(marcacao.contato().conversaId(), marcacao.contato().nome() == null ? "" : marcacao.contato().nome(),
				marcacao.contato().telefone());
		Compromisso criado;
		try {
			criado = equipe.marcar(pedido(ctx, marcacao, contato));
		}
		catch (ErroDaAgenda erro) {
			throw traduzir(erro, ctx.fuso(), "recursos");
		}
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saida(ctx, criado.id()));
	}

	// --- mover ---

	@PostMapping(BASE + "/compromissos/{id}/mover")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	@ComCorpoJson
	Object mover(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		Contexto ctx = contexto(requisicao);
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, MAIOR_ID);
		var in = CalendarioJson.lerMover(requisicao, ctx.fuso(), erros);
		erros.lancarSeHouver();
		var mover = Objects.requireNonNull(in);
		long compromissoId = Objects.requireNonNull(id);
		try {
			equipe.mover(compromissoId, mover.inicio(), mover.recursos(), mover.encaixe(), ctx.autor());
		}
		catch (ErroDaAgenda erro) {
			throw traduzir(erro, ctx.fuso(), "recursos");
		}
		return saida(ctx, compromissoId);
	}

	// --- cancelar, com ou sem aviso ao contato (DAG3.11) ---

	@PostMapping(BASE + "/compromissos/{id}/cancelar")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	@ComCorpoJson
	Object cancelar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		Contexto ctx = contexto(requisicao);
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, MAIOR_ID);
		boolean avisar = CalendarioJson.lerAvisarContato(requisicao, erros);
		erros.lancarSeHouver();
		long compromissoId = Objects.requireNonNull(id);
		if (avisar && !"editar".equals(CalendarioDaAgendaController.funcoes(permissoes, ctx.sessao()).get("atendimento_envio"))) {
			throw new ErroHttp(403, "atendimento_envio");
		}
		var feito = equipe.cancelar(compromissoId, ctx.autor(), avisar);
		return new CalendarioOut.CancelamentoOut(saida(ctx, consultas.compromisso(feito.compromisso().id())), feito.aviso());
	}

	// --- aprovar, confirmar, atendido, falta ---

	private Object mudar(String idBruto, HttpServletRequest requisicao, BiFunction<Long, Autor, Compromisso> acao) {
		Contexto ctx = contexto(requisicao);
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, MAIOR_ID);
		erros.lancarSeHouver();
		long compromissoId = Objects.requireNonNull(id);
		Compromisso mudado = acao.apply(compromissoId, ctx.autor());
		return saida(ctx, mudado.id());
	}

	@PostMapping(BASE + "/compromissos/{id}/aprovar")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	Object aprovar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		// Aprovar pelo painel só muda a situação: a mensagem ao contato é da AG4 (DAG3.10)
		return mudar(idBruto, requisicao, operacoes::aprovar);
	}

	@PostMapping(BASE + "/compromissos/{id}/confirmar")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	Object confirmar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		return mudar(idBruto, requisicao, operacoes::confirmar);
	}

	@PostMapping(BASE + "/compromissos/{id}/atendido")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	Object atendido(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		return mudar(idBruto, requisicao, operacoes::marcarAtendido);
	}

	@PostMapping(BASE + "/compromissos/{id}/falta")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	Object falta(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		return mudar(idBruto, requisicao, operacoes::marcarFalta);
	}

	// --- bloqueios (DAG3.12) ---

	private PedidoDeBloqueio pedidoDeBloqueio(Contexto ctx, HttpServletRequest requisicao) {
		var erros = new Erros();
		var in = CalendarioJson.lerBloqueio(requisicao, ctx.fuso(), erros);
		erros.lancarSeHouver();
		var bloqueio = Objects.requireNonNull(in);
		Long recursoId = bloqueio.recursoId();
		if (recursoId != null && consultas.configuracao().recursos().stream().noneMatch(r -> recursoId.equals(r.recurso().id()) && r.recurso().ativo())) {
			throw erroDoCampo("escolha uma pessoa, sala ou aparelho desta agenda", "recurso_id");
		}
		return new PedidoDeBloqueio(ctx.agendaId(), bloqueio.recursoId(), bloqueio.inicio(), bloqueio.fim(), bloqueio.motivo(), ctx.autor());
	}

	@PostMapping(BASE + "/bloqueios/previa")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	@ComCorpoJson
	Object previaDoBloqueio(HttpServletRequest requisicao) {
		Contexto ctx = contexto(requisicao);
		var pedido = pedidoDeBloqueio(ctx, requisicao);
		return new CalendarioOut.PreviaDoBloqueioOut(consultas.previaDoBloqueio(pedido).stream().map(c -> saida(ctx, c)).toList());
	}

	@PostMapping(BASE + "/bloqueios")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Object> bloquear(HttpServletRequest requisicao) {
		Contexto ctx = contexto(requisicao);
		var pedido = pedidoDeBloqueio(ctx, requisicao);
		try {
			var criado = operacoes.bloquear(pedido);
			return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(CalendarioJson.bloqueio(criado, ctx.fuso()));
		}
		catch (ErroDaAgenda erro) {
			throw traduzir(erro, ctx.fuso(), "recurso_id");
		}
	}

	@DeleteMapping(BASE + "/bloqueios/{id}")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "editar")
	ResponseEntity<Void> removerBloqueio(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		Contexto ctx = contexto(requisicao);
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, MAIOR_ID);
		erros.lancarSeHouver();
		operacoes.removerBloqueio(Objects.requireNonNull(id), ctx.autor());
		return ResponseEntity.noContent().build();
	}
}
