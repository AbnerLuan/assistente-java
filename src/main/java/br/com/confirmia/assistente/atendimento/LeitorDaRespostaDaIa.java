package br.com.confirmia.assistente.atendimento;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.painel.ResumoDosNumeros;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.ia.ConexaoDosNumeros;
import br.com.confirmia.assistente.base.ia.RespostaDaIaPorNumero;
import br.com.confirmia.assistente.base.limites.ConsumoDoCliente;
import br.com.confirmia.assistente.base.limites.LimitesDoCliente;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;

/**
 * Carrega os fatos de cada número do cliente do contexto (o RLS filtra as tabelas) e entrega a {@link RespostaDaIa} (spec U5 lote 2,
 * U4). Só leitura: não cria config, não registra aviso de limite, não fala com a Evolution.
 */
@Component
@NoPerfilAtendimento
public class LeitorDaRespostaDaIa implements RespostaDaIaPorNumero {

	/** O número e a resposta da IA nele. {@code conexao} é a mesma do {@code /api/numeros}. */
	public record DoNumero(long numeroId, @Nullable String apelido, boolean principal, boolean ativo, String conexao, String modo,
			String papel, String horario, boolean grupoConfigurado, boolean comServicos, boolean fatosDuradouros, RespostaDaIa.Resposta resposta) {
	}

	private final JdbcClient jdbc;
	private final EscolhaDoProvedor provedor;
	private final HorarioComercial horario;
	private final ConexaoDosNumeros conexoes;
	private final ConferenciaDoEnvio conferencia;
	private final ConsumoDoCliente consumo;
	private final LimitesDoCliente limites;

	LeitorDaRespostaDaIa(JdbcClient jdbc, EscolhaDoProvedor provedor, HorarioComercial horario, ConexaoDosNumeros conexoes,
			ConferenciaDoEnvio conferencia, ConsumoDoCliente consumo, LimitesDoCliente limites) {
		this.jdbc = jdbc;
		this.provedor = provedor;
		this.horario = horario;
		this.conexoes = conexoes;
		this.conferencia = conferencia;
		this.consumo = consumo;
		this.limites = limites;
	}

	/** O painel do cliente (base): os números ativos, sem o provedor do servidor. */
	@Override
	public List<RespostaDaIaPorNumero.DoNumero> doClienteAtual() {
		return porNumero(false).stream().map(n -> new RespostaDaIaPorNumero.DoNumero(n.numeroId(), n.apelido(), n.principal(), n.conexao(),
				n.comServicos(), n.resposta().responde(), n.fatosDuradouros(), n.resposta().motivo(), n.resposta().frase())).toList();
	}

	/**
	 * Um item por número. {@code paraEquipe=false} (o painel do cliente) deixa de fora o número inativo, menos o principal (o passo do
	 * Início é dele), e dá ao motivo {@code sem_provedor} a frase do cliente.
	 */
	public List<DoNumero> porNumero(boolean paraEquipe) {
		boolean provedorOk = provedor.configurado();
		boolean custoEstourado = provedor.nuvemAtiva() && custoDoMesEstourado();
		record Linha(long id, String apelido, boolean principal, boolean ativo, String status, String modo, String papel,
				String horarioJson, String fuso, String grupo, String base, int maxHora, int carenciaS) {
		}
		// Número sem linha em atendimento_config é desligado/atendimento, sem escrever nada (como em /modos)
		var linhas = jdbc.sql("SELECT n.id, n.apelido, n.principal, n.ativo, n.status, coalesce(c.modo, 'desligado') AS modo, "
				+ "coalesce(c.papel, 'atendimento') AS papel, coalesce(c.horario_json, '{}') AS horario_json, "
				+ "coalesce(c.fuso, 'America/Sao_Paulo') AS fuso, c.grupo_interno_jid, c.ia_base, "
				+ "coalesce(c.max_respostas_hora, 30) AS max_hora, coalesce(c.carencia_s, 0) AS carencia_s FROM numero n "
				+ "LEFT JOIN atendimento_config c ON c.numero_id = n.id ORDER BY n.id")
				.query((rs, i) -> new Linha(rs.getLong("id"), rs.getString("apelido"), rs.getBoolean("principal"), rs.getBoolean("ativo"),
						rs.getString("status"), rs.getString("modo"), rs.getString("papel"), rs.getString("horario_json"),
						rs.getString("fuso"), rs.getString("grupo_interno_jid"), rs.getString("ia_base"), rs.getInt("max_hora"),
						rs.getInt("carencia_s")))
				.list();
		var saida = new ArrayList<DoNumero>();
		// As respostas da última hora de todos os números, numa consulta só (e o custo do mês uma vez por pedido, acima)
		var naHora = conferencia.respostasNaHoraPorNumero(linhas.stream().map(Linha::id).toList());
		for (Linha l : linhas) {
			if (!paraEquipe && !l.ativo() && !l.principal()) {
				continue;
			}
			boolean sem = ResumoDosNumeros.semHorario(l.horarioJson());
			var cfg = new ConfigDoAtendimento.Config(l.id(), l.modo(), null, null, 0, l.carenciaS(), 0, l.horarioJson(), l.fuso(), l.maxHora(),
					0, l.grupo(), 0, null, null, null, l.base(), null, l.papel(), null, null, null, null);
			boolean dentro = !sem && horario.dentroAgora(cfg);
			String conexao = conexoes.conexao(l.id(), l.status());
			// O limite por hora só importa a quem responde de verdade
			boolean limiteHora = modoComIa(l.modo()) && naHora.getOrDefault(l.id(), 0) >= l.maxHora();
			var fatos = new RespostaDaIa.Fatos(l.ativo(), l.papel(), conexao, l.modo(), SecoesDaBase.temServicos(l.base()), provedorOk, dentro,
					sem, custoEstourado, limiteHora, l.carenciaS());
			var resposta = RespostaDaIa.decidir(fatos);
			if (!paraEquipe) {
				resposta = new RespostaDaIa.Resposta(resposta.responde(), resposta.motivo(), RespostaDaIa.fraseDoCliente(resposta.motivo(), l.carenciaS()));
			}
			saida.add(new DoNumero(l.id(), l.apelido(), l.principal(), l.ativo(), conexao, l.modo(), l.papel(),
					sem ? "sem_horario" : dentro ? "dentro" : "fora", l.grupo() != null && !l.grupo().isEmpty(), fatos.comServicos(),
					RespostaDaIa.fatosDuradouros(fatos), resposta));
		}
		return saida;
	}

	private static boolean modoComIa(String modo) {
		return !"desligado".equals(modo) && !"sombra".equals(modo);
	}

	/** O custo do mês chegou ao teto do cliente (a leitura de {@code PortaoDosLimites.custoEstourado}, sem registrar aviso). */
	private boolean custoDoMesEstourado() {
		BigDecimal teto = limites.doCliente().custoIaMesUsd();
		return teto != null && consumo.custoDoMes().compareTo(teto) >= 0;
	}
}
