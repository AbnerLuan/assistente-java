package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AgendaDoNumero;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.ServicoParaIa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O bloco {@code <agenda>} do conteúdo do usuário (AG4, DG4.10), depois de {@code </contexto>} e antes de {@code <conversa>}: o modo, o prazo de alteração, o calendário dos próximos 14
 * dias, os serviços que a IA pode e os que não pode marcar e os compromissos futuros desta conversa. Escapado como o resto (só {@code &}, {@code <} e {@code >}); nada de outros contatos
 * nem de observação.
 */
@Component
@NoPerfilAtendimento
class BlocoDaAgenda {

	private static final int DIAS = 14;
	private static final List<String> SEMANA = List.of("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo");

	private final ConsultasDaAgenda consultas;
	private final ListaDeEspera espera;
	private final Clock relogio;

	BlocoDaAgenda(ConsultasDaAgenda consultas, ListaDeEspera espera, Clock relogio) {
		this.consultas = consultas;
		this.espera = espera;
		this.relogio = relogio;
	}

	private static String esc(String texto) {
		return texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static String dataDa(java.time.Instant quando, ZoneId fuso) {
		var local = quando.atZone(fuso);
		return String.format("%02d/%02d", local.getDayOfMonth(), local.getMonthValue());
	}

	String montar(AgendaDoNumero agenda, boolean sugere, long conversaId) {
		ZoneId fuso = ZoneId.of(agenda.fuso());
		LocalDate hoje = relogio.instant().atZone(fuso).toLocalDate();
		Set<LocalDate> semExpediente = consultas.diasSemExpediente(hoje, hoje.plusDays(DIAS - 1));
		var linhas = new java.util.ArrayList<String>();
		linhas.add("<agenda>");
		linhas.add("Modo: " + (sugere ? "sugere (você reserva o horário e a equipe confirma)" : "marca (você marca o horário direto)"));
		linhas.add("Você pode remarcar ou cancelar até " + agenda.iaAlteraAteHoras() + " h antes do horário.");
		linhas.add("Próximos " + DIAS + " dias (fuso " + esc(agenda.fuso()) + "):");
		for (int i = 0; i < DIAS; i++) {
			LocalDate dia = hoje.plusDays(i);
			String rotulo = SEMANA.get(dia.getDayOfWeek().getValue() - 1) + ", " + String.format("%02d/%02d", dia.getDayOfMonth(), dia.getMonthValue());
			if (i == 0) {
				rotulo += " (hoje)";
			}
			else if (i == 1) {
				rotulo += " (amanhã)";
			}
			if (semExpediente.contains(dia)) {
				rotulo += " (sem expediente)";
			}
			linhas.add("<dia data=\"" + dia + "\">" + rotulo + "</dia>");
		}
		List<ServicoParaIa> servicos = consultas.servicosParaIa();
		var marcaveis = servicos.stream().filter(ServicoParaIa::iaPodeMarcar).toList();
		if (marcaveis.isEmpty()) {
			linhas.add("Nenhum serviço pode ser marcado por você: siga o pré-agendamento.");
		}
		else {
			linhas.add("Serviços que você pode marcar:");
			for (ServicoParaIa s : marcaveis) {
				String quem = s.quemFaz().size() > 1 ? " Quem faz: " + esc(String.join(", ", s.quemFaz())) + "." : "";
				String nota = s.notaParaIa() == null || s.notaParaIa().isBlank() ? "" : " Nota: " + esc(s.notaParaIa().strip());
				linhas.add("<servico id=\"" + s.id() + "\" duracao_min=\"" + s.duracaoMin() + "\">" + esc(s.nome()) + "." + quem + nota + "</servico>");
			}
		}
		var outros = servicos.stream().filter(s -> !s.iaPodeMarcar()).toList();
		if (!outros.isEmpty()) {
			linhas.add("Serviços que você não pode marcar (siga o pré-agendamento):");
			for (ServicoParaIa s : outros) {
				linhas.add("<servico id=\"" + s.id() + "\">" + esc(s.nome()) + "</servico>");
			}
		}
		List<CompromissoVisto> futuros = consultas.compromissosDaConversa(conversaId);
		if (!futuros.isEmpty()) {
			// AG5, DG5.9: a confirmação pedida da véspera: a resposta da pessoa ("sim", "outro horário", "não posso") é a esta confirmação
			var pedidas = consultas.confirmacoesPedidas(futuros.stream().map(v -> v.compromisso().id()).toList());
			// AG6, DG6.5: o pendente que é oferta da lista de espera leva a marca e até quando vale
			var ofertas = agenda.listaDeEspera() ? espera.ofertasDaConversa(conversaId) : java.util.Map.<Long, java.time.Instant>of();
			linhas.add("Compromissos futuros desta conversa:");
			for (CompromissoVisto v : futuros) {
				var c = v.compromisso();
				String servico = v.servicoNome() == null ? "" : " servico=\"" + esc(v.servicoNome()).replace("\"", "&quot;") + "\"";
				var pedida = pedidas.get(c.id());
				String confirmacao = pedida == null ? "" : " (confirmação pedida em " + dataDa(pedida, fuso) + ")";
				var validaAte = ofertas.get(c.id());
				String daEspera = validaAte == null ? ""
						: " (oferta da lista de espera, vale até "
								+ String.format("%02d:%02d", validaAte.atZone(fuso).getHour(), validaAte.atZone(fuso).getMinute()) + ")";
				linhas.add("<compromisso id=\"" + c.id() + "\"" + servico + " situacao=\"" + c.situacao().valor() + "\">" + esc(consultas.textoDoCompromisso(c))
						+ confirmacao + daEspera + "</compromisso>");
			}
		}
		linhas.add("</agenda>");
		return String.join("\n", linhas);
	}
}
