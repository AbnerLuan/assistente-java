package br.com.confirmia.assistente.atendimento.indicadores;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.indicadores.infra.LeiturasDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.infra.LeiturasDosIndicadores.ConversaLinha;
import br.com.confirmia.assistente.atendimento.indicadores.infra.LeiturasDosIndicadores.Evento;
import br.com.confirmia.assistente.atendimento.indicadores.infra.LeiturasDosIndicadores.Msg;
import br.com.confirmia.assistente.atendimento.ContagemDeTransferencias;
import br.com.confirmia.assistente.atendimento.HorarioComercial;
import br.com.confirmia.assistente.atendimento.Modos;
import br.com.confirmia.assistente.atendimento.Realertas;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.indicadores.SaudeESombra.NumeroLinha;
import br.com.confirmia.assistente.atendimento.indicadores.SaudeESombra.Pedido;
import br.com.confirmia.assistente.nucleo.ArredondamentoDoPython;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O cálculo dos indicadores do período (indicadores.py:137-512 e :569-589), em memória sobre as linhas lidas. Datas do banco são
 * hora local do processo, que aqui é a zona do {@link Clock} (D4 da spec 15). A ordem das operações é a do Python, porque ela muda
 * o resultado (D11): o primeiro por id, o último pedido por id, o {@code encerrada} em qualquer hora.
 *
 * Definições (as do "Como funciona" do painel):
 * <ul>
 * <li>rodada: mensagens seguidas do cliente, da primeira depois de uma que não é dele até a próxima da IA ou do atendente (a
 * resposta). Conta no dia em que começou. Sem resposta até 30 dias depois do fim do período, é "sem resposta", a não ser que o
 * último pedido real dela tenha terminado com {@code nao_responder} (aí a rodada sai de todas as contas);</li>
 * <li>resolvida pela IA: conversa atendida com resposta da IA e sem passagem para {@code humano} nem mensagem do atendente no
 * período, sobre as conversas atendidas com a IA ligada.</li>
 * </ul>
 */
@Component
@NoPerfilAtendimento
public class CalculoDosIndicadores {

	static final int SEM_RESPOSTA_MIN = SemRespostaAgora.SEM_RESPOSTA_MIN;
	/** O nome de quem respondeu pelo número sem dizer quem era (a mensagem do atendente sem {@code autor_nome}). */
	static final String SEM_IDENTIFICACAO = "Sem identificação";

	private record Cel(LocalDate dia, long numeroId) {
	}

	/** Quanto a IA resolveu sozinha: se ela estava ligada, as conversas atendidas com ela e as que ela resolveu sem passar para a equipe. */
	record ResolvidasPelaIa(boolean ligada, int conversas, int resolvidas) {

		@Nullable
		Double taxa() {
			return conversas == 0 ? null : ArredondamentoDoPython.round((double) resolvidas / conversas, 4);
		}
	}

	/** O que um atendente respondeu: as conversas e o tempo da primeira resposta de cada rodada (spec O, O4, "por atendente" do painel do cliente). */
	static final class DoAtendente {

		final Set<Long> conversas = new HashSet<>();
		final List<Double> tempos = new ArrayList<>();
	}

	/** O que se soma num dia de um número (a linha do CSV); os totais juntam as células. */
	static final class Celula {

		final Set<Long> conversas = new HashSet<>();
		int contatosNovos;
		int mensagens;
		int rodadas;
		int respondidasIa;
		int respondidasColaborador;
		int semResposta;
		final List<Double> temposIa = new ArrayList<>();
		final List<Double> temposColaborador = new ArrayList<>();
		final Set<Long> conversasComIa = new HashSet<>();
		final Set<Long> conversasComColaborador = new HashSet<>();
		int foraRodadas;
		int foraRespondidas;
		/** As conversas com ao menos uma rodada respondida fora do horário: o que o destaque do Início conta (spec U5, U10). */
		final Set<Long> foraConversas = new HashSet<>();
		final Map<String, Integer> transferencias = new LinkedHashMap<>();
		final List<Double> esperas = new ArrayList<>();
		/** As conversas que tiveram ao menos uma passagem para a equipe no período: "11 passagens em 5 conversas" (spec U5, U12). */
		final Set<Long> conversasTransferidas = new HashSet<>();
		/** A equipe escreveu ou assumiu pelo painel: não é passagem (spec X lote 3, DXL3.5), fica à parte. */
		int assumidasPelaEquipe;
		final Set<Long> conversasAssumidas = new HashSet<>();
		int transferenciasSemResposta;
		int transferenciasComRealerta;
		final Map<String, DoAtendente> atendentes = new LinkedHashMap<>();

		void somar(Celula o) {
			conversas.addAll(o.conversas);
			contatosNovos += o.contatosNovos;
			mensagens += o.mensagens;
			rodadas += o.rodadas;
			respondidasIa += o.respondidasIa;
			respondidasColaborador += o.respondidasColaborador;
			semResposta += o.semResposta;
			temposIa.addAll(o.temposIa);
			temposColaborador.addAll(o.temposColaborador);
			conversasComIa.addAll(o.conversasComIa);
			conversasComColaborador.addAll(o.conversasComColaborador);
			foraRodadas += o.foraRodadas;
			foraRespondidas += o.foraRespondidas;
			foraConversas.addAll(o.foraConversas);
			o.transferencias.forEach((k, v) -> transferencias.merge(k, v, Integer::sum));
			esperas.addAll(o.esperas);
			conversasTransferidas.addAll(o.conversasTransferidas);
			assumidasPelaEquipe += o.assumidasPelaEquipe;
			conversasAssumidas.addAll(o.conversasAssumidas);
			transferenciasSemResposta += o.transferenciasSemResposta;
			transferenciasComRealerta += o.transferenciasComRealerta;
			o.atendentes.forEach((nome, a) -> {
				var meu = atendentes.computeIfAbsent(nome, k -> new DoAtendente());
				meu.conversas.addAll(a.conversas);
				meu.tempos.addAll(a.tempos);
			});
		}

		int totalDeTransferencias() {
			return transferencias.values().stream().mapToInt(Integer::intValue).sum();
		}
	}

	private final LeiturasDosIndicadores leituras;
	private final Clock relogio;
	private final HorarioComercial horario;
	private final Modos modos;
	private final ConfigDoAtendimento configs;
	private final SaudeESombra saudeESombra;

	CalculoDosIndicadores(LeiturasDosIndicadores leituras, Clock relogio, HorarioComercial horario, Modos modos, ConfigDoAtendimento configs,
			SaudeESombra saudeESombra) {
		this.leituras = leituras;
		this.relogio = relogio;
		this.horario = horario;
		this.modos = modos;
		this.configs = configs;
		this.saudeESombra = saudeESombra;
	}

	/** {@code hoje()}: a data de {@code db.agora()}, a hora local do Clock. */
	public LocalDate hoje() {
		return LocalDate.now(relogio);
	}

	/** Os indicadores completos (a resposta de {@code GET /indicadores}), na ordem das chaves do Python. */
	public Map<String, Object> indicadores(Periodo periodo, Long numeroId) {
		var atual = new Calculo(periodo, numeroId);
		Periodo anterior = PeriodoDosIndicadores.anterior(periodo);
		var antes = new Calculo(anterior, numeroId);
		var todos = saudeESombra.numeros(null);
		var doFiltro = todos.stream().filter(n -> numeroId == null || n.id() == numeroId).toList();
		var periodoSaida = new LinkedHashMap<String, Object>();
		periodoSaida.put("desde", periodo.desde().toString());
		periodoSaida.put("ate", periodo.ate().toString());
		periodoSaida.put("dias", periodo.dias());
		var numerosSaida = new ArrayList<Map<String, Object>>();
		for (NumeroLinha n : todos) {
			var item = new LinkedHashMap<String, Object>();
			item.put("numero_id", n.id());
			item.put("apelido", n.apelido());
			numerosSaida.add(item);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("periodo", periodoSaida);
		saida.put("numero_id", numeroId);
		saida.put("numeros", numerosSaida);
		saida.putAll(atual.totais());
		saida.put("por_numero", atual.porNumero(doFiltro));
		saida.put("por_dia", atual.porDia());
		saida.put("mapa_hora", atual.mapa);
		saida.put("saude", atual.saude(doFiltro));
		saida.put("sombra", saudeESombra.sombra(periodo, numeroId));
		var anteriorSaida = new LinkedHashMap<String, Object>();
		anteriorSaida.put("desde", anterior.desde().toString());
		anteriorSaida.put("ate", anterior.ate().toString());
		anteriorSaida.putAll(antes.totais());
		saida.put("anterior", anteriorSaida);
		saida.put("sem_resposta_min", SEM_RESPOSTA_MIN);
		return saida;
	}

	/** Só os totais do período, na mesma conta e na mesma forma que {@code indicadores} põe na raiz (o Início do painel do cliente, spec P, D7). */
	@SuppressWarnings("NullAway") // sem número: todos os números do cliente, como a rota de indicadores
	public Map<String, Object> totais(Periodo periodo) {
		return new Calculo(periodo, null).totais();
	}

	/** Como {@link #totais(Periodo)}, mas o bloco {@code fora_do_horario} conta só as células dos números dados (os que têm horário configurado). */
	@SuppressWarnings("NullAway")
	public Map<String, Object> totais(Periodo periodo, java.util.Set<Long> numerosDoForaDoHorario) {
		return new Calculo(periodo, null).totais(numerosDoForaDoHorario);
	}

	/** Como {@link #totais(Periodo, java.util.Set)}, só de um número (spec O, O7: o seletor de número do Início); {@code numeroId} nulo soma todos. */
	public Map<String, Object> totais(Periodo periodo, java.util.Set<Long> numerosDoForaDoHorario, @Nullable Long numeroId) {
		return new Calculo(periodo, numeroId).totais(numerosDoForaDoHorario);
	}

	/** {@code Calculo}: um período (e, opcionalmente, um número): as células por (dia, número) e os totais que não se somam por dia. */
	Calculo calcular(Periodo periodo, Long numeroId) {
		return new Calculo(periodo, numeroId);
	}

	final class Calculo {

		final LocalDate inicio;
		final LocalDate fim;
		final @Nullable Long numeroId;
		private final String de;
		private final String ate;
		private final String cargaAte;
		final Map<Cel, Celula> celulas = new LinkedHashMap<>();
		final int[][] mapa = new int[7][24];
		private final Map<Long, ConversaLinha> conversas;
		private final Map<Long, ConfigDoAtendimento.Config> configsDoPeriodo;
		private final Map<Long, Predicate<ZonedDateTime>> horarios = new HashMap<>();
		private final List<Pedido> pedidos;
		private int resolvidas;
		private int baseIa;
		private boolean iaLigada;
		private Map<Long, String> anterioresAoPeriodo = Map.of();

		Calculo(Periodo periodo, @Nullable Long numeroId) {
			this.inicio = periodo.desde();
			this.fim = periodo.ate();
			this.numeroId = numeroId;
			var limites = PeriodoDosIndicadores.limites(periodo);
			this.de = limites.inicio();
			this.ate = limites.fim();
			// Respostas e fins de transferência ainda contam até o horizonte depois do período
			this.cargaAte = PeriodoDosIndicadores
					.limites(new Periodo(inicio, fim.plusDays(PeriodoDosIndicadores.HORIZONTE_RESPOSTA_DIAS))).fim();
			this.conversas = leituras.conversas(numeroId);
			this.configsDoPeriodo = configs.configs(numeroId);
			configsDoPeriodo.forEach((nid, cfg) -> horarios.put(nid, horario.verificador(cfg)));
			this.pedidos = saudeESombra.pedidosReais(de, cargaAte, numeroId);
			calcular();
		}

		private Celula celula(LocalDate dia, long numero) {
			return celulas.computeIfAbsent(new Cel(dia, numero), k -> new Celula());
		}

		private boolean noPeriodo(MomentoDoBanco momento) {
			LocalDate d = momento.data();
			return !d.isBefore(inicio) && !d.isAfter(fim);
		}

		// --- cálculo ---

		private Map<Long, Set<LocalDate>> diasComIa() {
			var dias = new HashMap<Long, Set<LocalDate>>();
			for (Pedido p : pedidos) {
				if (noPeriodo(p.em())) {
					dias.computeIfAbsent(p.numeroId(), k -> new HashSet<>()).add(p.em().data());
				}
			}
			LocalDate agora = hoje();
			if (!agora.isBefore(inicio) && !agora.isAfter(fim)) {
				configsDoPeriodo.forEach((nid, cfg) -> {
					if (cfg.modo() != null && modos.real(cfg.modo())) {
						dias.computeIfAbsent(nid, k -> new HashSet<>()).add(agora);
					}
				});
			}
			return dias;
		}

		private void calcular() {
			for (ConversaLinha c : conversas.values()) {
				MomentoDoBanco criada = MomentoDoBanco.ler(c.criadaEm());
				if (criada != null && noPeriodo(criada)) {
					celula(criada.data(), c.numeroId()).contatosNovos++;
				}
			}
			var mensagens = leituras.mensagens(numeroId, de, cargaAte);
			var eventos = leituras.eventos(numeroId, de, cargaAte);
			var pedidosPorConversa = new HashMap<Long, List<Pedido>>();
			for (Pedido p : pedidos) {
				pedidosPorConversa.computeIfAbsent(p.conversaId(), k -> new ArrayList<>()).add(p);
			}
			var diasComIa = diasComIa();
			iaLigada = diasComIa.values().stream().anyMatch(s -> !s.isEmpty());

			// A mensagem anterior ao período das conversas que abrem com o cliente: uma consulta para todas
			var primeirosDoCliente = new HashMap<Long, Long>();
			mensagens.forEach((conversaId, lista) -> {
				if (conversas.containsKey(conversaId) && !lista.isEmpty() && "user".equals(lista.getFirst().papel())) {
					primeirosDoCliente.put(conversaId, lista.getFirst().id());
				}
			});
			anterioresAoPeriodo = leituras.anterioresAoPeriodo(primeirosDoCliente);
			mensagens.forEach((conversaId, lista) -> {
				ConversaLinha conversa = conversas.get(conversaId);
				if (conversa != null) {
					mensagensDaConversa(conversa, lista, pedidosPorConversa.getOrDefault(conversaId, List.of()));
				}
			});
			eventos.forEach((conversaId, lista) -> {
				ConversaLinha conversa = conversas.get(conversaId);
				if (conversa != null) {
					transferenciasDaConversa(conversa, lista, mensagens.getOrDefault(conversaId, List.of()));
				}
			});

			// Resolvidas pela IA: conversa inteira no período, depois das mensagens e dos eventos
			mensagens.forEach((conversaId, lista) -> {
				ConversaLinha conversa = conversas.get(conversaId);
				if (conversa == null) {
					return;
				}
				var noPeriodo = lista.stream().filter(m -> noPeriodo(m.em())).toList();
				var diasDoCliente = new HashSet<LocalDate>();
				noPeriodo.stream().filter(m -> "user".equals(m.papel())).forEach(m -> diasDoCliente.add(m.em().data()));
				var diasIa = diasComIa.getOrDefault(conversa.numeroId(), Set.of());
				if (diasDoCliente.isEmpty() || diasDoCliente.stream().noneMatch(diasIa::contains)) {
					return;
				}
				baseIa++;
				boolean assistant = noPeriodo.stream().anyMatch(m -> "assistant".equals(m.papel()));
				boolean atendente = noPeriodo.stream().anyMatch(m -> "atendente".equals(m.papel()));
				boolean passou = eventos.getOrDefault(conversaId, List.of()).stream()
						.anyMatch(ev -> "estado_alterado".equals(ev.tipo()) && "humano".equals(ev.para()) && noPeriodo(ev.em()));
				if (assistant && !atendente && !passou) {
					resolvidas++;
				}
			});
		}

		private void mensagensDaConversa(ConversaLinha conversa, List<Msg> lista, List<Pedido> pedidosDela) {
			long numero = conversa.numeroId();
			Predicate<ZonedDateTime> dentro = horarios.get(numero);
			// Por atendente: quanto o cliente esperou, desde a última mensagem dele, pela primeira mensagem de uma pessoa da equipe (a IA no meio não zera a espera)
			Msg ultimaDoCliente = null;
			boolean pessoaJaRespondeu = false;
			for (Msg m : lista) {
				if ("user".equals(m.papel())) {
					ultimaDoCliente = m;
					pessoaJaRespondeu = false;
					if (noPeriodo(m.em())) {
						Celula celula = celula(m.em().data(), numero);
						celula.mensagens++;
						celula.conversas.add(conversa.id());
						mapa[m.em().local().getDayOfWeek().getValue() - 1][m.em().local().getHour()]++;
					}
				}
				else if ("atendente".equals(m.papel()) && noPeriodo(m.em())) {
					var doAtendente = celula(m.em().data(), numero).atendentes.computeIfAbsent(nomeDoAtendente(m), k -> new DoAtendente());
					doAtendente.conversas.add(conversa.id());
					if (ultimaDoCliente != null && !pessoaJaRespondeu) {
						doAtendente.tempos.add(segundos(ultimaDoCliente.em(), m.em()));
					}
					pessoaJaRespondeu = true;
				}
			}
			// Rodadas: a que já vinha de antes do período (a mensagem anterior é do cliente) não conta
			Msg primeira = null;
			long ultimaId = 0;
			boolean conta = false;
			boolean aberta = false;
			String anterior = anterioresAoPeriodo.get(conversa.id());
			for (Msg m : lista) {
				if ("user".equals(m.papel())) {
					if (!aberta) {
						aberta = true;
						primeira = m;
						conta = !"user".equals(anterior);
					}
					ultimaId = m.id();
				}
				else if (aberta) {
					fecharRodada(conversa, primeira, ultimaId, conta, m, pedidosDela, dentro);
					aberta = false;
				}
				anterior = m.papel();
			}
			if (aberta) {
				fecharRodada(conversa, primeira, ultimaId, conta, null, pedidosDela, dentro);
			}
		}

		private void fecharRodada(ConversaLinha conversa, Msg primeira, long ultimaId, boolean conta, Msg resposta,
				List<Pedido> pedidosDela, Predicate<ZonedDateTime> dentro) {
			if (!conta || !noPeriodo(primeira.em())) {
				return;
			}
			if (resposta == null) {
				// A empresa decidiu não responder: a rodada sai das contas
				Pedido ultimo = null;
				for (Pedido p : pedidosDela) {
					if (p.ultimaMsgClienteId() != null && primeira.id() <= p.ultimaMsgClienteId() && p.ultimaMsgClienteId() <= ultimaId) {
						ultimo = p;
					}
				}
				if (ultimo != null && "nao_responder".equals(ultimo.acao())) {
					return;
				}
			}
			Celula celula = celula(primeira.em().data(), conversa.numeroId());
			celula.rodadas++;
			// naive.astimezone(): a hora de parede é da zona do Clock (D4); no buraco do horário de verão e na sobreposição vale o fold=0
			boolean fora = dentro != null && !dentro.test(ZonedDateTime.ofLocal(primeira.em().local(), relogio.getZone(), null));
			if (fora) {
				celula.foraRodadas++;
			}
			if (resposta == null) {
				celula.semResposta++;
				return;
			}
			if (fora) {
				celula.foraRespondidas++;
				celula.foraConversas.add(conversa.id());
			}
			double segundos = segundos(primeira.em(), resposta.em());
			if ("assistant".equals(resposta.papel())) {
				celula.respondidasIa++;
				celula.temposIa.add(segundos);
				celula.conversasComIa.add(conversa.id());
			}
			else {
				celula.respondidasColaborador++;
				celula.temposColaborador.add(segundos);
				celula.conversasComColaborador.add(conversa.id());
			}
		}

		private static String nomeDoAtendente(Msg resposta) {
			String nome = resposta.autorNome() == null ? "" : resposta.autorNome().strip();
			return nome.isEmpty() ? SEM_IDENTIFICACAO : nome;
		}

		private double segundos(MomentoDoBanco de, MomentoDoBanco ate) {
			return Math.max(0.0, (double) (ate.emMicros() - de.emMicros()) / 1_000_000.0);
		}

		private void transferenciasDaConversa(ConversaLinha conversa, List<Evento> eventosDela, List<Msg> mensagensDela) {
			var doAtendente = mensagensDela.stream().filter(m -> "atendente".equals(m.papel())).toList();
			for (int i = 0; i < eventosDela.size(); i++) {
				Evento ev = eventosDela.get(i);
				if (!"estado_alterado".equals(ev.tipo()) || !"humano".equals(ev.para()) || !noPeriodo(ev.em())) {
					continue;
				}
				Celula celula = celula(ev.em().data(), conversa.numeroId());
				String grupo = ContagemDeTransferencias.grupoDaTransferencia(ev.origem(), ev.dadosJson());
				if (ContagemDeTransferencias.assumidaPelaEquipe(grupo)) {
					celula.assumidasPelaEquipe++;
					celula.conversasAssumidas.add(conversa.id());
					continue;
				}
				celula.transferencias.merge(grupo, 1, Integer::sum);
				celula.conversasTransferidas.add(conversa.id());
				if (ev.origem() == null || !ContagemDeTransferencias.ESPERAM_ATENDENTE.contains(ev.origem())) {
					continue;
				}
				// Termina na primeira mensagem do atendente; a volta à IA (ou o silêncio) antes dela é transferência sem resposta
				Msg resposta = null;
				for (Msg m : doAtendente) {
					if (m.em().emMicros() >= ev.em().emMicros()) {
						resposta = m;
						break;
					}
				}
				Evento encerrada = null;
				for (Evento e : eventosDela.subList(i + 1, eventosDela.size())) {
					if ("estado_alterado".equals(e.tipo()) && ("ia".equals(e.para()) || "silenciada".equals(e.para()))) {
						encerrada = e;
						break;
					}
				}
				if (resposta != null && encerrada != null && encerrada.em().emMicros() < resposta.em().emMicros()) {
					resposta = null;
				}
				MomentoDoBanco fimDaEspera = resposta != null ? resposta.em() : (encerrada != null ? encerrada.em() : null);
				for (Evento e : eventosDela.subList(i + 1, eventosDela.size())) {
					if (Realertas.EVENTO_REALERTA.equals(e.tipo()) && e.em().emMicros() >= ev.em().emMicros()
							&& (fimDaEspera == null || e.em().emMicros() <= fimDaEspera.emMicros())) {
						celula.transferenciasComRealerta++;
						break;
					}
				}
				if (resposta == null) {
					celula.transferenciasSemResposta++;
				}
				else {
					celula.esperas.add(segundos(ev.em(), resposta.em()));
				}
			}
		}

		// --- saídas ---

		/** Cada dia do período. */
		List<LocalDate> dias() {
			var saida = new ArrayList<LocalDate>();
			for (LocalDate d = inicio; !d.isAfter(fim); d = d.plusDays(1)) {
				saida.add(d);
			}
			return saida;
		}

		/** A conta de quanto a IA resolveu sozinha no período (a mesma que {@code totais} põe em {@code ia}). */
		ResolvidasPelaIa resolvidasPelaIa() {
			return new ResolvidasPelaIa(iaLigada, baseIa, resolvidas);
		}

		/** Todas as células do período somadas (o que o painel do cliente lê). */
		Celula total() {
			return juntar(celulas.values().stream());
		}

		Celula celulaDe(LocalDate dia, long numero) {
			Celula c = celulas.get(new Cel(dia, numero));
			return c == null ? new Celula() : c;
		}

		private Celula juntar(java.util.stream.Stream<Celula> lista) {
			var total = new Celula();
			lista.forEach(total::somar);
			return total;
		}

		/** Os blocos que também vão no período anterior, para o delta. */
		Map<String, Object> totais() {
			return totais(null);
		}

		/** {@code paraOFora} não nulo: o bloco {@code fora_do_horario} soma só as células desses números. */
		Map<String, Object> totais(java.util.@org.jspecify.annotations.Nullable Set<Long> paraOFora) {
			Celula total = juntar(celulas.values().stream());
			Celula totalDoFora = paraOFora == null ? total
					: juntar(celulas.entrySet().stream().filter(e -> paraOFora.contains(e.getKey().numeroId())).map(Map.Entry::getValue));
			var volume = new LinkedHashMap<String, Object>();
			volume.put("conversas_atendidas", total.conversas.size());
			volume.put("contatos_novos", total.contatosNovos);
			volume.put("mensagens_recebidas", total.mensagens);
			var ia = new LinkedHashMap<String, Object>();
			ia.put("ligada", iaLigada);
			ia.put("conversas", baseIa);
			ia.put("resolvidas", resolvidas);
			ia.put("taxa", baseIa == 0 ? null : ArredondamentoDoPython.round((double) resolvidas / baseIa, 4));
			var ambos = new ArrayList<>(total.temposIa);
			ambos.addAll(total.temposColaborador);
			var tempos = new LinkedHashMap<String, Object>();
			tempos.put("rodadas", total.rodadas);
			tempos.put("respondidas_ia", total.respondidasIa);
			tempos.put("respondidas_colaborador", total.respondidasColaborador);
			tempos.put("sem_resposta", total.semResposta);
			tempos.put("primeira_resposta", Estatistica.tempos(ambos).paraMapa());
			tempos.put("primeira_resposta_ia", Estatistica.tempos(total.temposIa).paraMapa());
			tempos.put("primeira_resposta_colaborador", Estatistica.tempos(total.temposColaborador).paraMapa());
			tempos.put("espera_transferencia", Estatistica.tempos(total.esperas).paraMapa());
			var motivos = new ArrayList<String>(ContagemDeTransferencias.ROTULOS_DE_PASSAGEM.keySet());
			var extras = new TreeSet<>(total.transferencias.keySet());
			extras.removeAll(ContagemDeTransferencias.ROTULOS_DE_PASSAGEM.keySet());
			motivos.addAll(extras);
			var porMotivo = new ArrayList<Map<String, Object>>();
			for (String motivo : motivos) {
				var item = new LinkedHashMap<String, Object>();
				item.put("motivo", motivo);
				item.put("rotulo", ContagemDeTransferencias.ROTULOS_DE_PASSAGEM.getOrDefault(motivo, motivo));
				item.put("total", total.transferencias.getOrDefault(motivo, 0));
				porMotivo.add(item);
			}
			var transferencias = new LinkedHashMap<String, Object>();
			transferencias.put("total", total.totalDeTransferencias());
			transferencias.put("por_motivo", porMotivo);
			if (paraOFora != null) {
				// Só o Início do cliente pede as contagens em conversas; a Visão geral da equipe segue com o mesmo corpo de sempre
				transferencias.put("conversas", total.conversasTransferidas.size());
			}
			var assumidas = new LinkedHashMap<String, Object>();
			assumidas.put("total", total.assumidasPelaEquipe);
			assumidas.put("conversas", total.conversasAssumidas.size());
			transferencias.put("assumidas_pela_equipe", assumidas);
			transferencias.put("sem_resposta", total.transferenciasSemResposta);
			transferencias.put("com_realerta", total.transferenciasComRealerta);
			var fora = new LinkedHashMap<String, Object>();
			fora.put("rodadas", totalDoFora.foraRodadas);
			fora.put("respondidas", totalDoFora.foraRespondidas);
			if (paraOFora != null) {
				fora.put("conversas", totalDoFora.foraConversas.size());
			}
			var saida = new LinkedHashMap<String, Object>();
			saida.put("volume", volume);
			saida.put("ia", ia);
			saida.put("tempos", tempos);
			saida.put("transferencias", transferencias);
			saida.put("fora_do_horario", fora);
			return saida;
		}

		List<Map<String, Object>> porDia() {
			var saida = new ArrayList<Map<String, Object>>();
			for (LocalDate dia : dias()) {
				Celula celula = juntar(celulas.entrySet().stream().filter(e -> e.getKey().dia().equals(dia)).map(Map.Entry::getValue));
				var colaborador = celula.conversasComColaborador;
				var soIa = new LinkedHashSet<>(celula.conversasComIa);
				soIa.removeAll(colaborador);
				var item = new LinkedHashMap<String, Object>();
				item.put("dia", dia.toString());
				item.put("conversas", celula.conversas.size());
				// A conversa do dia que teve resposta do colaborador conta para ele; só da IA, para ela
				item.put("respondidas_colaborador", colaborador.size());
				item.put("respondidas_ia", soIa.size());
				saida.add(item);
			}
			return saida;
		}

		List<Map<String, Object>> porNumero(List<NumeroLinha> numeros) {
			var saida = new ArrayList<Map<String, Object>>();
			for (NumeroLinha n : numeros) {
				Celula celula = juntar(celulas.entrySet().stream().filter(e -> e.getKey().numeroId() == n.id()).map(Map.Entry::getValue));
				int recebidas = celula.totalDeTransferencias();
				var item = new LinkedHashMap<String, Object>();
				item.put("numero_id", n.id());
				item.put("apelido", n.apelido());
				item.put("conversas", celula.conversas.size());
				item.put("respondidas_ia", celula.respondidasIa);
				item.put("transferencias_recebidas", recebidas);
				item.put("primeira_resposta_colaborador", Estatistica.tempos(celula.temposColaborador).paraMapa());
				item.put("espera_transferencia", Estatistica.tempos(celula.esperas).paraMapa());
				item.put("sem_resposta", celula.semResposta);
				saida.add(item);
			}
			return saida;
		}

		Map<String, Object> saude(List<NumeroLinha> numeros) {
			return SaudeESombra.saude(pedidos.stream().filter(p -> noPeriodo(p.em())).toList(), numeros);
		}
	}
}
