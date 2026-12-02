package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.VaoLivre;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O resumo da manhã (AG7, DG7.9): na {@code resumo_hora} do dia (fuso da agenda), só em dia com expediente, no grupo de cada número da agenda e nos telefones do dono. Uma vez por dia por destino
 * ({@code agenda_aviso_do_dia}, tipo {@code resumo_da_manha}, destino {@code grupo} ou o id do telefone), reservado antes de enviar. Só hora, nome, serviço e situação; nunca observação nem telefone de contato.
 * O dono só recebe dentro da janela de 08:00 às 20:00 (a reserva só é feita quando o envio pode sair).
 */
@Component
@NoPerfilAtendimento
public class ResumoDaManha {

	private static final Logger log = LoggerFactory.getLogger(ResumoDaManha.class);
	static final String TIPO = "resumo_da_manha";
	static final int LINHAS = 40;
	static final int VAOS = 3;

	private final PercursoDosClientes percurso;
	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final AvisosDaAgenda avisos;
	private final AvisoAoGrupoDaAgenda grupo;
	private final AvisosAoDono dono;
	private final TelefonesDoDono telefones;
	private final NumerosDoAgendador numeros;
	private final JdbcClient jdbc;
	private final Clock relogio;

	ResumoDaManha(PercursoDosClientes percurso, PortaoDaAgenda portao, ConsultasDaAgenda consultas, AvisosDaAgenda avisos, AvisoAoGrupoDaAgenda grupo,
			AvisosAoDono dono,
			TelefonesDoDono telefones, NumerosDoAgendador numeros, JdbcClient jdbc, Clock relogio) {
		this.percurso = percurso;
		this.portao = portao;
		this.consultas = consultas;
		this.avisos = avisos;
		this.grupo = grupo;
		this.dono = dono;
		this.telefones = telefones;
		this.numeros = numeros;
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Uma volta em cada cliente ativo com a agenda ligada; devolve quantos resumos saíram. */
	public int voltarEmCadaCliente() {
		var enviados = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: resumo da manhã", cliente -> enviados.addAndGet(voltar()));
		return enviados.get();
	}

	/** Uma volta no cliente do contexto. Nunca lança (a não ser o cancelamento). */
	int voltar() {
		try {
			return voltarSemProteger();
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha no resumo da manhã ({})", falha.getClass().getSimpleName());
			return 0;
		}
	}

	private int voltarSemProteger() {
		if (!portao.valeParaCliente()) {
			return 0;
		}
		Agenda agenda;
		try {
			agenda = consultas.agenda();
		}
		catch (ErroDaAgenda semAgenda) {
			return 0;
		}
		telefones.sincronizar();
		if (!agenda.ativa() || !avisos.ligado("resumo")) {
			return 0;
		}
		ZoneId fuso = ZoneId.of(agenda.fuso());
		var agora = relogio.instant().atZone(fuso);
		// O resumo é do dia da hora configurada: sai de {@code resumo_hora} até 2 h depois (o teto pode cair no dia seguinte: 23:30 vale até 01:30); passado o teto, o do dia é pulado
		// (decisão da AG7: um resumo da manhã às 15 h não ajuda ninguém). Antes da hora de hoje, ainda vale o de ontem se ele estiver dentro das 2 h.
		LocalTime hora = LocalTime.parse(avisos.resumoHora());
		LocalDate hojeCivil = agora.toLocalDate();
		final LocalDate hoje = agora.isBefore(hojeCivil.atTime(hora).atZone(fuso)) ? hojeCivil.minusDays(1) : hojeCivil;
		var inicio = hoje.atTime(hora).atZone(fuso);
		if (agora.isBefore(inicio) || agora.isAfter(inicio.plusHours(2))) {
			return 0;
		}
		if (consultas.diasSemExpediente(hoje, hoje).contains(hoje)) {
			return 0;
		}
		List<Long> ids = consultas.numerosDaAgenda(agenda.idGravado()).stream().sorted().toList();
		// O texto é montado só se algum destino vai mesmo reservar, e uma vez só
		var montado = new java.util.function.Supplier<String>() {
			private @org.jspecify.annotations.Nullable String pronto;

			@Override
			public String get() {
				if (pronto == null) {
					pronto = montar(agenda, hoje, fuso);
				}
				return pronto;
			}
		};
		int enviados = 0;
		// Uma vez por grupo e dia (não por número): a chave é o menor id dos números do grupo, esteja ele de pé ou não; quem envia é o menor de pé
		var porGrupo = new LinkedHashMap<String, List<Long>>();
		for (long numeroId : ids) {
			String g = grupo.grupoDe(numeroId);
			if (g != null) {
				porGrupo.computeIfAbsent(g, k -> new ArrayList<>()).add(numeroId);
			}
		}
		for (List<Long> doGrupo : porGrupo.values()) {
			long envia = doGrupo.stream().filter(n -> !numeros.parado(n) && grupo.podeAvisar(n)).findFirst().orElse(-1L);
			if (envia >= 0 && reservar(doGrupo.getFirst(), hoje, "grupo")) {
				grupo.avisarODia(envia, montado.get());
				enviados++;
			}
		}
		enviados += dono.avisarDoDia(hoje, TIPO, montado);
		return enviados;
	}

	/** Reserva o resumo do dia para o destino: verdadeiro só para quem reservou. */
	private boolean reservar(long numeroId, LocalDate dia, String destino) {
		return jdbc.sql("INSERT INTO agenda_aviso_do_dia (numero_id, dia, tipo, enviado_em, destino) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
				.params(numeroId, dia, TIPO, OffsetDateTime.ofInstant(relogio.instant(), ZoneOffset.UTC), destino).update() > 0;
	}

	/** O texto do resumo: total, por profissional uma linha por compromisso, pendentes de qualquer dia e até 3 vãos livres. Sem observação. */
	String montar(Agenda agenda, LocalDate hoje, ZoneId fuso) {
		List<CompromissoVisto> dia = consultas.compromissos(hoje, hoje, null, false);
		var s = new StringBuilder("☀️ Agenda de ").append(TextosDoGrupo.dia(hoje)).append(": ")
				.append(dia.size()).append(dia.size() == 1 ? " compromisso" : " compromissos");
		var porProfissional = new LinkedHashMap<String, List<String>>();
		for (CompromissoVisto v : dia) {
			Compromisso c = v.compromisso();
			String quem = c.recursos().stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).map(RecursoEscolhido::nome).findFirst().orElse("Sem profissional");
			String situacao = c.situacao() == Situacao.PENDENTE ? "⏳ pendente" : c.situacao() == Situacao.CONFIRMADO ? "✓ confirmado" : "? sem confirmação";
			String servico = v.servicoNome() == null ? c.titulo() : v.servicoNome();
			porProfissional.computeIfAbsent(quem, k -> new ArrayList<>()).add(TextosDoGrupo.horario(c.inicio(), fuso).substring(10) + " "
					+ FerramentasDoGrupo.nomeSeguro(c.contatoNome()) + (servico == null || servico.isBlank() ? "" : " · " + servico) + " · " + situacao);
		}
		int usadas = 0;
		for (Map.Entry<String, List<String>> e : porProfissional.entrySet()) {
			s.append("\n\n").append(e.getKey()).append(':');
			for (String linha : e.getValue()) {
				if (usadas++ < LINHAS) {
					s.append('\n').append(linha);
				}
			}
		}
		if (usadas > LINHAS) {
			s.append("\ne mais ").append(usadas - LINHAS);
		}
		List<CompromissoVisto> pendentes = consultas.compromissos(hoje, hoje.plusDays(Math.max(1, agenda.horizonteDias())), null, false).stream()
				.filter(v -> v.compromisso().situacao() == Situacao.PENDENTE).toList();
		if (!pendentes.isEmpty()) {
			s.append("\n\n⏳ Pendentes de aprovação: ").append(pendentes.size());
		}
		List<VaoLivre> vaos = consultas.vaosLivres(hoje);
		for (int i = 0; i < Math.min(VAOS, vaos.size()); i++) {
			VaoLivre v = vaos.get(i);
			s.append(i == 0 ? "\n\n" : "\n").append("Livre: ").append(TextosDoGrupo.horario(v.inicio(), fuso).substring(10)).append("–")
					.append(TextosDoGrupo.horario(v.fim(), fuso).substring(10)).append(" com ").append(v.recursoNome());
		}
		return s.toString();
	}
}
