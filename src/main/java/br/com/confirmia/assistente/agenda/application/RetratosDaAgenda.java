package br.com.confirmia.assistente.agenda.application;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Recurso;
import br.com.confirmia.assistente.agenda.Servico;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas.Bloqueado;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas.RecursoDaOferta;
import br.com.confirmia.assistente.agenda.domain.CalculoDeOfertas.Retrato;
import br.com.confirmia.assistente.agenda.domain.Expediente;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** Monta o retrato que o cálculo do motor precisa (o único lugar que lê o banco para ele): regras da agenda, serviço, recursos elegíveis, ocupações e bloqueios da janela. */
@Component
@NoPerfilAtendimento
final class RetratosDaAgenda {

	/** O retrato e se falta recurso ativo de algum tipo que o serviço exige (nesse caso {@code recursos} do retrato vai vazio: nada é oferecido). */
	record Montado(Retrato retrato, boolean faltaRecurso) {

		CalculoDeOfertas calculo() {
			return new CalculoDeOfertas(retrato);
		}
	}

	private static final long MARGEM_DIAS = 1;

	private final RepositorioDaAgenda repositorio;

	RetratosDaAgenda(RepositorioDaAgenda repositorio) {
		this.repositorio = repositorio;
	}

	/** {@code de} e {@code ate} delimitam o que será consultado; as ocupações e bloqueios vêm com um dia de margem para cada lado (os colados e o "minutos no dia" olham em volta). */
	Montado montar(Agenda agenda, Servico servico, Instant de, Instant ate) {
		return montar(agenda, servico, de, ate, null);
	}

	Montado montar(Agenda agenda, Servico servico, Instant de, Instant ate, @Nullable Long ignorarCompromisso) {
		return montar(agenda, servico, de, ate, ignorarCompromisso, null);
	}

	/** Como {@link #montar(Agenda, Servico, Instant, Instant)}, sem as ocupações de {@code ignorarCompromisso} (a prévia de mover não conflita com o próprio compromisso). */
	Montado montar(Agenda agenda, Servico servico, Instant de, Instant ate, @Nullable Long ignorarCompromisso, @Nullable Long recursoFixo) {
		ZoneId fuso = ZoneId.of(agenda.fuso());
		Expediente expediente = Expediente.de(agenda.expedienteJson(), fuso);
		List<Recurso> todos = repositorio.recursosDaAgenda(agenda.idGravado());
		Set<Long> listados = Set.copyOf(servico.recursoIds());
		var exigidos = EnumSet.noneOf(Tipo.class);
		var elegiveis = new ArrayList<Recurso>();
		if (listados.isEmpty()) {
			exigidos.add(Tipo.PROFISSIONAL);
			todos.stream().filter(r -> r.ativo() && r.tipo() == Tipo.PROFISSIONAL).forEach(elegiveis::add);
		}
		else {
			for (Recurso r : todos) {
				if (listados.contains(r.id())) {
					exigidos.add(r.tipo());
					if (r.ativo()) {
						elegiveis.add(r);
					}
				}
			}
		}
		if (recursoFixo != null) {
			// quem atende já foi escolhido: o tipo dele só tem esse recurso (se ele não atende o serviço, nada é oferecido)
			Recurso fixo = elegiveis.stream().filter(r -> recursoFixo.equals(r.id())).findFirst().orElse(null);
			if (fixo == null) {
				elegiveis.clear();
			}
			else {
				elegiveis.removeIf(r -> r.tipo() == fixo.tipo() && !recursoFixo.equals(r.id()));
			}
		}
		boolean falta = false;
		for (Tipo tipo : exigidos) {
			falta = falta || elegiveis.stream().noneMatch(r -> r.tipo() == tipo);
		}
		var recursos = new ArrayList<RecursoDaOferta>();
		if (!falta) {
			for (Recurso r : elegiveis) {
				recursos.add(new RecursoDaOferta(r.idGravado(), r.tipo(), r.nome(), r.ordem(),
						r.expedienteJson() == null ? null : Expediente.de(r.expedienteJson(), fuso)));
			}
		}
		Instant janelaDe = de.minus(java.time.Duration.ofDays(MARGEM_DIAS));
		Instant janelaAte = ate.plus(java.time.Duration.ofDays(MARGEM_DIAS));
		var ocupacoes = repositorio.ocupacoes(elegiveis.stream().map(Recurso::id).toList(), janelaDe, janelaAte, ignorarCompromisso);
		var bloqueios = new ArrayList<Bloqueado>();
		for (var b : repositorio.bloqueios(agenda.idGravado(), janelaDe, janelaAte)) {
			bloqueios.add(new Bloqueado(b.recursoId(), b.periodo()));
		}
		int menorServico = servico.duracaoMin();
		for (Servico s : repositorio.servicosAtivos(agenda.idGravado())) {
			menorServico = Math.min(menorServico, s.duracaoMin());
		}
		int profissionais = (int) todos.stream().filter(r -> r.ativo() && r.tipo() == Tipo.PROFISSIONAL).count();
		var retrato = new Retrato(fuso, expediente, agenda.antecedenciaMin(), agenda.horizonteDias(), agenda.passoMin(), agenda.distribuicao(),
				servico.duracaoMin(),
				servico.pausaInicioMin(), servico.pausaMin(), servico.intervaloDepoisMin(), menorServico, List.copyOf(recursos), ocupacoes,
				List.copyOf(bloqueios), profissionais);
		return new Montado(retrato, falta);
	}
}
