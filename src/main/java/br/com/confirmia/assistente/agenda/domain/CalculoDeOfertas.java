package br.com.confirmia.assistente.agenda.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.CandidatosDeInicio.Ocupado;

/**
 * O motor de horários sem banco (CAG1.3, CAG1.4, CAG1.8): recebe o retrato da agenda (regras, serviço, recursos, ocupações e bloqueios) e devolve os horários livres na ordem da oferta
 * inteligente. É o mesmo cálculo que confere o início pedido pela IA ({@link #escolher}). Tudo no fuso da agenda: "hoje", o expediente, os feriados e o texto.
 */
public final class CalculoDeOfertas {

	/** Um recurso elegível para o serviço; {@code expediente} nulo = segue o da agenda. */
	public record RecursoDaOferta(long id, Tipo tipo, String nome, int ordem, @Nullable Expediente expediente) {
	}

	/** Um bloqueio: da agenda inteira ({@code recursoId} nulo) ou de um recurso. */
	public record Bloqueado(@Nullable Long recursoId, Intervalo periodo) {
	}

	/** O retrato que o cálculo precisa. {@code recursos} são os elegíveis para o serviço (um de cada tipo exigido será escolhido). */
	public record Retrato(ZoneId fuso, Expediente expediente, int antecedenciaMin, int horizonteDias, int passoMin, String distribuicao, int duracaoMin,
			@Nullable Integer pausaInicioMin, @Nullable Integer pausaMin, int intervaloDepoisMin, int menorServicoMin, List<RecursoDaOferta> recursos,
			List<Ocupado> ocupacoes, List<Bloqueado> bloqueios, int profissionaisAtivos) {
	}

	private final Retrato r;

	public CalculoDeOfertas(Retrato retrato) {
		this.r = retrato;
	}

	/** O fim (exclusivo) do horizonte: o começo do dia seguinte a {@code hoje + horizonte_dias}, no fuso da agenda. */
	public Instant limiteDoHorizonte(Instant agora) {
		LocalDate hoje = agora.atZone(r.fuso()).toLocalDate();
		return hoje.plusDays(r.horizonteDias() + 1L).atStartOfDay(r.fuso()).toInstant();
	}

	public Instant primeiroInstanteOferecivel(Instant agora) {
		return agora.plusSeconds(r.antecedenciaMin() * 60L);
	}

	public List<Opcao> calcular(Instant agora, Instant de, Instant ate, @Nullable Long recursoPreferido, @Nullable Periodo periodo, int quantidade) {
		Instant limite = limiteDoHorizonte(agora);
		Instant minimo = de.isAfter(primeiroInstanteOferecivel(agora)) ? de : primeiroInstanteOferecivel(agora);
		Instant maximo = ate.isBefore(limite) ? ate : limite;
		if (!maximo.isAfter(minimo) || quantidade <= 0) {
			return List.of();
		}
		LocalDate primeiro = minimo.atZone(r.fuso()).toLocalDate();
		LocalDate ultimo = maximo.minusNanos(1).atZone(r.fuso()).toLocalDate();
		boolean umDiaSo = de.atZone(r.fuso()).toLocalDate().equals(ate.minusNanos(1).atZone(r.fuso()).toLocalDate());
		var preferidos = recursoPreferido == null ? Map.<Tipo, Long>of() : preferidoComoFixo(recursoPreferido);
		var livres = new ArrayList<OfertaInteligente.Candidata>();
		for (LocalDate dia = primeiro; !dia.isAfter(ultimo); dia = dia.plusDays(1)) {
			List<Intervalo> faixas = r.expediente().faixasDoDia(dia);
			if (faixas.isEmpty()) {
				continue;
			}
			for (Instant inicio : CandidatosDeInicio.doDia(dia, r.fuso(), faixas, r.duracaoMin(), r.intervaloDepoisMin(), r.passoMin(), r.ocupacoes())) {
				if (inicio.isBefore(minimo) || !inicio.isBefore(ate) || inicio.plusSeconds(r.duracaoMin() * 60L).isAfter(limite)) {
					continue;
				}
				if (periodo != null && !periodo.contem(inicio.atZone(r.fuso()).getHour())) {
					continue;
				}
				Optional<List<RecursoDaOferta>> escolha = escolher(inicio, Map.of(), recursoPreferido, true, false);
				if (escolha.isEmpty()) {
					continue;
				}
				boolean usaPreferido = !preferidos.isEmpty()
						&& escolha.get().stream().anyMatch(rec -> recursoPreferido != null && rec.id() == recursoPreferido);
				livres.add(new OfertaInteligente.Candidata(opcao(inicio, escolha.get()), dia, encosta(inicio, escolha.get()), usaPreferido));
			}
		}
		return OfertaInteligente.selecionar(livres, quantidade, umDiaSo);
	}

	/** O que o motor diz de um início pedido: livre, ocupado (cabe nas regras, mas o recurso está tomado) ou fora da oferta (nem a grade, o expediente, o bloqueio ou o horizonte o oferecem). */
	public enum Veredito {
		LIVRE, OCUPADO, FORA_DA_OFERTA
	}

	/** O veredito e, quando livre, os recursos escolhidos (um de cada tipo exigido). */
	public record Avaliacao(Veredito veredito, List<RecursoDaOferta> recursos) {
	}

	/**
	 * Confere um início pedido. {@code regrasDaIa} (origem {@code ia}, DA10): o início tem de ser um que o motor ofereceria agora (grade ou colado, expediente, bloqueio, antecedência, horizonte,
	 * intervalo depois); a equipe só esbarra em ocupação, e o {@code encaixe} nem nela. {@code fixos} limita um tipo a um recurso.
	 */
	public Avaliacao avaliar(Instant agora, Instant inicio, Map<Tipo, Long> fixos, boolean regrasDaIa, boolean encaixe) {
		if (regrasDaIa) {
			Instant fim = inicio.plusSeconds(r.duracaoMin() * 60L);
			if (inicio.isBefore(primeiroInstanteOferecivel(agora)) || fim.isAfter(limiteDoHorizonte(agora))) {
				return new Avaliacao(Veredito.FORA_DA_OFERTA, List.of());
			}
			LocalDate dia = inicio.atZone(r.fuso()).toLocalDate();
			List<Intervalo> faixas = r.expediente().faixasDoDia(dia);
			if (faixas.isEmpty()
					|| !CandidatosDeInicio.doDia(dia, r.fuso(), faixas, r.duracaoMin(), r.intervaloDepoisMin(), r.passoMin(), r.ocupacoes()).contains(inicio)
					|| escolher(inicio, fixos, null, true, true).isEmpty()) {
				return new Avaliacao(Veredito.FORA_DA_OFERTA, List.of());
			}
			var livres = escolher(inicio, fixos, null, true, false);
			return livres.isPresent() ? new Avaliacao(Veredito.LIVRE, livres.get()) : new Avaliacao(Veredito.OCUPADO, List.of());
		}
		var livres = escolher(inicio, fixos, null, false, encaixe);
		return livres.isPresent() ? new Avaliacao(Veredito.LIVRE, livres.get()) : new Avaliacao(Veredito.OCUPADO, List.of());
	}

	private Map<Tipo, Long> preferidoComoFixo(long preferido) {
		var mapa = new EnumMap<Tipo, Long>(Tipo.class);
		for (RecursoDaOferta rec : r.recursos()) {
			if (rec.id() == preferido) {
				mapa.put(rec.tipo(), preferido);
			}
		}
		return mapa;
	}

	/**
	 * Escolhe um recurso de cada tipo exigido para o início, ou vazio se não dá. {@code fixos} limita um tipo a um recurso. {@code regrasDeOferta}: confere expediente (da agenda e do recurso), bloqueio
	 * e o intervalo depois (a equipe marca sem elas, DA10). {@code ignorarOcupacao}: o encaixe, que não olha as ocupações dos recursos.
	 */
	public Optional<List<RecursoDaOferta>> escolher(Instant inicio, Map<Tipo, Long> fixos, @Nullable Long preferido, boolean regrasDeOferta,
			boolean ignorarOcupacao) {
		Intervalo total = new Intervalo(inicio, inicio.plusSeconds(r.duracaoMin() * 60L));
		if (regrasDeOferta) {
			if (!r.expediente().cabe(total)) {
				return Optional.empty();
			}
			for (Bloqueado b : r.bloqueios()) {
				if (b.recursoId() == null && b.periodo().sobrepoe(total)) {
					return Optional.empty();
				}
			}
		}
		var porTipo = new LinkedHashMap<Tipo, List<RecursoDaOferta>>();
		for (Tipo tipo : Tipo.values()) {
			for (RecursoDaOferta rec : r.recursos()) {
				if (rec.tipo() == tipo) {
					porTipo.computeIfAbsent(tipo, t -> new ArrayList<>()).add(rec);
				}
			}
		}
		LocalDate dia = inicio.atZone(r.fuso()).toLocalDate();
		var escolhidos = new ArrayList<RecursoDaOferta>();
		for (var entrada : porTipo.entrySet()) {
			var livres = new ArrayList<Distribuicao.Candidato>();
			var porId = new LinkedHashMap<Long, RecursoDaOferta>();
			for (RecursoDaOferta rec : entrada.getValue()) {
				Long fixo = fixos.get(rec.tipo());
				if (fixo != null && fixo != rec.id()) {
					continue;
				}
				if (aceita(rec, total, regrasDeOferta, ignorarOcupacao)) {
					livres.add(new Distribuicao.Candidato(rec.id(), rec.ordem()));
					porId.put(rec.id(), rec);
				}
			}
			if (livres.isEmpty()) {
				return Optional.empty();
			}
			var minutos = new LinkedHashMap<Long, Long>();
			for (var c : livres) {
				minutos.put(c.id(), minutosNoDia(c.id(), dia));
			}
			escolhidos.add(porId.get(Distribuicao.escolher(r.distribuicao(), livres, minutos, preferido).id()));
		}
		return escolhidos.isEmpty() ? Optional.empty() : Optional.of(escolhidos);
	}

	private boolean aceita(RecursoDaOferta rec, Intervalo total, boolean regrasDeOferta, boolean ignorarOcupacao) {
		if (regrasDeOferta) {
			if (rec.expediente() != null && !rec.expediente().cabe(total)) {
				return false;
			}
			for (Bloqueado b : r.bloqueios()) {
				if (b.recursoId() != null && b.recursoId() == rec.id() && b.periodo().sobrepoe(total)) {
					return false;
				}
			}
		}
		if (ignorarOcupacao) {
			return true;
		}
		int folga = regrasDeOferta ? r.intervaloDepoisMin() : 0;
		for (Intervalo parte : PartesDoServico.ocupacoes(rec.tipo(), total.inicio(), r.duracaoMin(), r.pausaInicioMin(), r.pausaMin())) {
			// o intervalo depois do próprio serviço vale depois da última parte (a que termina com o serviço)
			Instant fimComFolga = parte.fim().equals(total.fim()) ? parte.fim().plusSeconds(folga * 60L) : parte.fim();
			for (Ocupado o : r.ocupacoes()) {
				if (o.recursoId() != rec.id()) {
					continue;
				}
				Instant fimDoOutro = regrasDeOferta ? o.fimComFolga() : o.intervalo().fim();
				if (parte.inicio().isBefore(fimDoOutro) && o.intervalo().inicio().isBefore(fimComFolga)) {
					return false;
				}
			}
		}
		return true;
	}

	private long minutosNoDia(long recursoId, LocalDate dia) {
		Instant de = dia.atStartOfDay(r.fuso()).toInstant();
		Instant ate = dia.plusDays(1).atStartOfDay(r.fuso()).toInstant();
		long total = 0;
		for (Ocupado o : r.ocupacoes()) {
			if (o.recursoId() == recursoId && o.intervalo().inicio().isBefore(ate) && de.isBefore(o.intervalo().fim())) {
				Instant ini = o.intervalo().inicio().isAfter(de) ? o.intervalo().inicio() : de;
				Instant fim = o.intervalo().fim().isBefore(ate) ? o.intervalo().fim() : ate;
				total += java.time.Duration.between(ini, fim).toMinutes();
			}
		}
		return total;
	}

	public Opcao opcao(Instant inicio, List<RecursoDaOferta> recursos) {
		String profissional = recursos.stream().filter(rec -> rec.tipo() == Tipo.PROFISSIONAL).map(RecursoDaOferta::nome).findFirst().orElse(null);
		var escolhidos = recursos.stream().map(rec -> new RecursoEscolhido(rec.id(), rec.tipo(), rec.nome())).toList();
		return new Opcao(inicio, inicio.plusSeconds(r.duracaoMin() * 60L), escolhidos,
				TextoDaOpcao.de(inicio, r.fuso(), profissional, r.profissionaisAtivos()));
	}

	/** O início toca o que o cerca e não deixa vão menor que o menor serviço em nenhum recurso (a regra do agrupamento da oferta inteligente). */
	private boolean encosta(Instant inicio, List<RecursoDaOferta> recursos) {
		Intervalo total = new Intervalo(inicio, inicio.plusSeconds(r.duracaoMin() * 60L));
		Optional<Intervalo> faixa = r.expediente().faixaQueContem(total);
		if (faixa.isEmpty()) {
			return false;
		}
		boolean toca = false;
		for (RecursoDaOferta rec : recursos) {
			Instant anterior = faixa.get().inicio();
			Instant seguinte = faixa.get().fim();
			for (Ocupado o : r.ocupacoes()) {
				if (o.recursoId() != rec.id()) {
					continue;
				}
				if (!o.intervalo().fim().isAfter(inicio) && o.intervalo().fim().isAfter(anterior)) {
					anterior = o.intervalo().fim();
				}
				if (!o.intervalo().inicio().isBefore(total.fim()) && o.intervalo().inicio().isBefore(seguinte)) {
					seguinte = o.intervalo().inicio();
				}
			}
			long antes = java.time.Duration.between(anterior, inicio).toMinutes();
			long depois = java.time.Duration.between(total.fim(), seguinte).toMinutes();
			if (OfertaInteligente.pequeno(antes, r.menorServicoMin()) || OfertaInteligente.pequeno(depois, r.menorServicoMin())) {
				return false;
			}
			toca = toca || OfertaInteligente.toca(antes) || OfertaInteligente.toca(depois);
		}
		return toca;
	}
}
