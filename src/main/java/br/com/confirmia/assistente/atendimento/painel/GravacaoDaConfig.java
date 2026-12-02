package br.com.confirmia.assistente.atendimento.painel;

import br.com.confirmia.assistente.painel.ModeloComFerramentaForcada;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.EmpresaDoAtendimento;
import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor;
import br.com.confirmia.assistente.atendimento.HorarioComercial;
import br.com.confirmia.assistente.atendimento.LinhaDoBanco;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.painel.ClienteAnthropicModelos;
import br.com.confirmia.assistente.painel.Modelo;

/**
 * A leitura e a gravação da configuração do número (rotas.py:406-502). A primeira conferência do papel roda antes da Evolution,
 * sem transação; a segunda e a gravação ficam na mesma transação (D6), e a violação do índice único da migração 0011 (dois números
 * de comandos) vira 409. Nunca devolve a URL nem a credencial da empresa, nem a chave da Anthropic (garantia 5).
 */
@Component
@NoPerfilAtendimento
public class GravacaoDaConfig {

	static final String COMANDOS = "comandos";
	static final String JA_EXISTE_COMANDOS = "já existe um número de comandos: volte aquele para atendimento antes";

	/** O que a config do número devolve do banco, na ordem da tabela. */
	private static final String COLUNAS = "numero_id, modo, agente_id, limite_diario_usd, agrupamento_s, carencia_s, retorno_ia_min, "
			+ "horario_json, fuso, max_respostas_hora, max_turnos_ia, grupo_interno_jid, alerta_sem_resposta_min, mensagem_transferencia, "
			+ "atualizado_em, ia_instrucoes, ia_base, ia_modelo, papel";

	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;
	private final ConfigDoAtendimento configs;
	private final HorarioComercial horario;
	private final EscolhaDoProvedor provedor;
	private final EmpresaDoAtendimento empresa;
	private final ClienteAnthropicModelos modelos;
	private final NumerosDoPerfil doPerfil;
	private final ClienteEvolution evolution;

	GravacaoDaConfig(JdbcClient jdbc, TransactionTemplate transacao, ConfigDoAtendimento configs, HorarioComercial horario,
			EscolhaDoProvedor provedor, EmpresaDoAtendimento empresa, ClienteAnthropicModelos modelos, NumerosDoPerfil doPerfil,
			ClienteEvolution evolution) {
		this.jdbc = jdbc;
		this.transacao = transacao;
		this.configs = configs;
		this.horario = horario;
		this.provedor = provedor;
		this.empresa = empresa;
		this.modelos = modelos;
		this.doPerfil = doPerfil;
		this.evolution = evolution;
	}

	/** {@code _config_saida}: as colunas na ordem da tabela, sem o JSON dos autorizados, e depois os extras. */
	public Map<String, Object> saida(long numeroId) {
		// Do provedor, só o nome e o booleano: nunca a URL, a credencial da empresa nem a chave da Anthropic
		boolean configurado = provedor.configurado();
		ConfigDoAtendimento.Config cfg = configs.config(numeroId);
		// As colunas listadas (as da tabela, menos o JSON dos autorizados, que sai como lista): coluna nova não vai sozinha à API
		var linha = jdbc.sql("SELECT " + COLUNAS + " FROM atendimento_config WHERE numero_id = ?").param(numeroId)
				.query((rs, i) -> LinhaDoBanco.doResultSet(rs)).single();
		linha.put("comandos_autorizados", configs.comandosAutorizados(cfg));
		linha.put("provedor", provedor.nuvemAtiva() ? EscolhaDoProvedor.NUVEM : EscolhaDoProvedor.EMPRESA);
		linha.put("provedor_configurado", configurado);
		// Sinônimo antigo, para o painel de antes da spec 12
		linha.put("endpoint_configurado", configurado);
		linha.put("gateway_ativo", empresa.gatewayAtivo());
		return linha;
	}

	/**
	 * Decisão 1 da spec 27: um número de comandos só, que entra em 'desligado' e sem cliente esperando atendente, e cujo modo
	 * não sai de 'desligado' enquanto ele for de comandos.
	 */
	private void conferirPapel(long numeroId, Map<String, Object> campos) {
		ConfigDoAtendimento.Config atual = configs.config(numeroId);
		Object papel = campos.containsKey("papel") ? campos.get("papel") : atual.papel();
		Object modo = campos.containsKey("modo") ? campos.get("modo") : atual.modo();
		if (!COMANDOS.equals(papel)) {
			return;
		}
		if (COMANDOS.equals(atual.papel())) {
			if (!"desligado".equals(modo)) {
				throw new ErroHttp(422, "o número de comandos fica sempre no modo desligado");
			}
			return;
		}
		Long outro = configs.numeroDeComandosId();
		if (outro != null && outro != numeroId) {
			throw new ErroHttp(409, JA_EXISTE_COMANDOS);
		}
		if (!"desligado".equals(modo)) {
			throw new ErroHttp(409, "para virar número de comandos, o número precisa estar no modo desligado");
		}
		if (configs.temConversaAguardando(numeroId)) {
			throw new ErroHttp(409, "há cliente aguardando atendente neste número: atenda antes de mudar o papel");
		}
	}

	/** Os modelos que o campo ia_modelo aceita. No empresa a Anthropic não é chamada nem para listar: só a lista de reserva. */
	private Set<String> modelosAceitos() {
		List<Modelo> lista = ModeloComFerramentaForcada
				.filtrar(provedor.nuvemAtiva() ? modelos.modelos() : ClienteAnthropicModelos.MODELOS_RESERVA);
		return lista.stream().map(Modelo::id).collect(Collectors.toSet());
	}

	/** Atualiza só os campos enviados (já validados pelo modelo) e devolve a configuração. */
	public Map<String, Object> gravar(long numeroId, Map<String, Object> enviados) {
		var campos = new LinkedHashMap<>(enviados);
		// O sombra e os modos reais dependem do provedor (o Literal do modelo já restringe os nomes)
		if (campos.containsKey("modo") && !"desligado".equals(campos.get("modo")) && !provedor.configurado()) {
			if (provedor.nuvemAtiva()) {
				throw new ProvedorNaoConfigurado("IA na nuvem não configurada no servidor");
			}
			throw new ProvedorNaoConfigurado("endpoint da empresa não configurado");
		}
		for (String campo : List.of("ia_instrucoes", "ia_base")) {
			if (campos.containsKey(campo)) {
				Object valor = campos.get(campo);
				campos.put(campo, valor == null || ((String) valor).isEmpty() ? null : valor);
			}
		}
		if (campos.get("ia_modelo") != null && !modelosAceitos().contains((String) campos.get("ia_modelo"))) {
			throw new ErroHttp(422, "modelo de IA desconhecido: escolha um da lista");
		}
		try {
			if (campos.containsKey("horario_json")) {
				campos.put("horario_json", JsonDoPythonLido.dumps(horario.validarHorario(campos.get("horario_json")), false));
			}
			if (campos.containsKey("fuso")) {
				campos.put("fuso", horario.validarFuso(campos.get("fuso")));
			}
		}
		catch (HorarioComercial.HorarioInvalido invalido) {
			throw new ErroHttp(422, invalido.getMessage());
		}
		if (campos.containsKey("comandos_autorizados")) {
			try {
				@SuppressWarnings("unchecked")
				var lista = AutorizadosDeComandos.normalizar((List<String>) campos.remove("comandos_autorizados"));
				campos.put("comandos_autorizados_json", AutorizadosDeComandos.json(lista));
			}
			catch (IllegalArgumentException invalido) {
				throw new ErroHttp(422, invalido.getMessage());
			}
		}
		// Antes da Evolution, para recusar logo; conferido de novo junto da gravação, abaixo
		conferirPapel(numeroId, campos);
		String grupo = (String) campos.get("grupo_interno_jid");
		if (grupo != null && !grupo.equals(configs.config(numeroId).grupoInternoJid())) {
			// Só um grupo de que a instância participa (o aviso sai por ela). O mesmo grupo de antes não é conferido de novo:
			// salvar outro campo não depende da Evolution
			Numero numero = doPerfil.numeroDoPerfil(numeroId, "listar os grupos");
			boolean entre = evolution.listarGrupos(numero.instancia()).stream().anyMatch(g -> grupo.equals(g.get("jid")));
			if (!entre) {
				throw new ErroHttp(422, "grupo interno não está entre os grupos do WhatsApp deste número");
			}
		}
		try {
			// A conferência do papel e do modo e a gravação, na mesma transação: um PUT que gravou durante a espera da
			// Evolution acima (o número virou de comandos, ou outro virou) vale
			transacao.executeWithoutResult(status -> {
				conferirPapel(numeroId, campos);
				configs.atualizarConfig(numeroId, campos);
			});
		}
		catch (DataAccessException violacao) {
			// Dois PUTs ao mesmo tempo: o índice único da 0011 segura o segundo número de comandos
			if (violacao.getMessage() != null && violacao.getMessage().toUpperCase(java.util.Locale.ROOT).contains("UNIQUE")) {
				throw new ErroHttp(409, JA_EXISTE_COMANDOS);
			}
			throw violacao;
		}
		return saida(numeroId);
	}
}
