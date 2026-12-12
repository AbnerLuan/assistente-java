package br.com.confirmia.assistente.suporte;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ProximoPassoDaEquipe;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.ContasDeTeste;
import br.com.confirmia.assistente.base.equipe.provisionamento.Aprovacao;
import br.com.confirmia.assistente.base.equipe.provisionamento.EtapasDaAtivacao;
import br.com.confirmia.assistente.base.equipe.provisionamento.FormularioDeAtivacao;
import br.com.confirmia.assistente.base.equipe.suporte.AtendimentosDeSuporte;
import br.com.confirmia.assistente.base.equipe.suporte.FichasDosClientes;
import br.com.confirmia.assistente.base.equipe.suporte.ResumoDoCliente;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes.ClienteNaLista;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A ficha do cliente (spec Suporte, S2, D5): conta, assinatura com as cobranças, a fotografia (números, limites e avisos), os acessos da equipe e o suporte (os minutos do mês e os
 * últimos atendimentos). Tudo vem da camada da equipe, menos o aviso de base em bloco único (U14: só o id e o apelido dos números, lidos pelo caminho explícito da equipe, {@link BasesEmBlocoUnico}): abrir a ficha não é acesso ao cliente e não vai à auditoria dele. As ações de cobrança
 * não moram aqui: são as rotas da assinatura (D5).
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
public class FichaDoCliente {

	static final int ULTIMOS = 20;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final ResumosDosClientes resumos;
	private final FichasDosClientes fichas;
	private final AtendimentosDeSuporte atendimentos;
	private final ListaDeClientes lista;
	private final Aprovacao aprovacao;
	private final ProximoPassoDaEquipe proximoPasso;
	private final BasesEmBlocoUnico blocoUnico;
	private final EtapasDaAtivacao etapas;
	private final Clock relogio;
	private final ContasDeTeste contasDeTeste;

	FichaDoCliente(ResumosDosClientes resumos, FichasDosClientes fichas, AtendimentosDeSuporte atendimentos, ListaDeClientes lista, Aprovacao aprovacao,
			ProximoPassoDaEquipe proximoPasso, BasesEmBlocoUnico blocoUnico, EtapasDaAtivacao etapas, Clock relogio,
			ContasDeTeste contasDeTeste) {
		this.contasDeTeste = contasDeTeste;
		this.etapas = etapas;
		this.blocoUnico = blocoUnico;
		this.relogio = relogio;
		this.aprovacao = aprovacao;
		this.proximoPasso = proximoPasso;
		this.resumos = resumos;
		this.fichas = fichas;
		this.atendimentos = atendimentos;
		this.lista = lista;
	}

	/** A ficha do cliente; vazio se o cliente não existe. */
	public Optional<Map<String, Object>> montar(long clienteId) {
		Optional<ClienteNaLista> achado = resumos.doCliente(clienteId);
		if (achado.isEmpty()) {
			return Optional.empty();
		}
		ClienteNaLista cliente = achado.get();
		ResumoDoCliente resumo = cliente.resumo();
		Map<String, Object> conta = fichas.conta(clienteId);
		var ficha = new LinkedHashMap<String, Object>();
		var dados = new LinkedHashMap<String, Object>();
		dados.put("id", cliente.id());
		dados.put("nome", cliente.nome());
		dados.put("situacao", cliente.situacao());
		dados.put("criado_em", conta == null ? null : conta.get("criado_em"));
		boolean deTeste = contasDeTeste.e(clienteId);
		dados.put("conta_de_teste", deTeste);
		// A marca (motivo, quando e quem) é só da equipe; some quando a conta nunca foi marcada
		dados.put("conta_de_teste_marca", contasDeTeste.ultima(clienteId).map(m -> {
			var marca = new LinkedHashMap<String, Object>();
			marca.put("marcada", m.marcada());
			marca.put("motivo", m.motivo());
			marca.put("em", m.em().toString());
			marca.put("por", m.por());
			return marca;
		}).orElse(null));
		ficha.put("cliente", dados);
		ficha.put("conta", conta);
		var cadastro = aprovacao.doCliente(clienteId);
		ficha.put("cadastro", cadastro.map(c -> cadastro(c, fichas.telefoneDoResponsavelNosDados(clienteId))).orElse(null));
		ficha.put("proximo_passo", cadastro.map(proximoPasso::de).orElse(null));
		// Spec X, lote 2 (DXL2.3): as seis etapas da ativação, só para o cadastro já aprovado
		ficha.put("ativacao", cadastro.filter(c -> c.aprovadoEm() != null).map(c -> etapas.doCliente(clienteId, "ativo".equals(c.situacao()))).orElse(null));
		ficha.put("assinatura", fichas.assinatura(clienteId));
		ficha.put("resumo", resumo == null ? null : lista.medidas(resumo, lista.atencao(resumo), deTeste));
		ficha.put("avisos", avisos(resumo));
		// U14: os números com a base num bloco só (id e apelido); a tela avisa "distribuir nas seções"
		ficha.put("bases_em_bloco_unico", blocoUnico.doCliente(clienteId));
		ficha.put("acessos", fichas.acessos(clienteId, ULTIMOS, relogio.instant()));
		var suporte = new LinkedHashMap<String, Object>();
		suporte.put("minutos_mes", atendimentos.minutosDoMes(clienteId));
		suporte.put("ultimos", atendimentos.ultimos(clienteId, ULTIMOS).stream().map(FichaDoCliente::atendimento).toList());
		ficha.put("suporte", suporte);
		return Optional.of(ficha);
	}

	/** As seis etapas da ativação do cliente, para a resposta da rota que a equipe usa para marcá-las. */
	public List<EtapasDaAtivacao.Etapa> etapasDe(long clienteId) {
		boolean aprovado = aprovacao.doCliente(clienteId).map(c -> c.aprovadoEm() != null && "ativo".equals(c.situacao()))
				.orElseGet(() -> resumos.doCliente(clienteId).map(c -> "ativo".equals(c.situacao())).orElse(false));
		return etapas.doCliente(clienteId, aprovado);
	}

	/**
	 * Quem é a clínica e quem responde por ela (spec K1, G2/G3/G4), lido do cadastro: o nome da clínica do formulário, o responsável (nome, e-mail e o WhatsApp do formulário), quem
	 * aprovou e o "próximo passo da equipe". {@code null} sem ativação (o cliente da instalação).
	 */
	private static Map<String, Object> cadastro(Aprovacao.Cadastro c, @Nullable String telefoneDosDados) {
		var respostas = c.formulario().respostas();
		var responsavel = new LinkedHashMap<String, Object>();
		responsavel.put("nome", c.responsavel().nome());
		responsavel.put("email", c.responsavel().email());
		responsavel.put("whatsapp", respostas.get(FormularioDeAtivacao.WHATSAPP));
		// Uma fonte só para exibir o telefone do responsável (spec U5, U13): os dados cadastrais; sem eles, o do formulário de ativação, dito como tal. Nada é copiado para o banco (o
		// Asaas lê responsavel_telefone dos dados cadastrais como o telefone de cobrança).
		String doFormulario = respostas.get(FormularioDeAtivacao.WHATSAPP);
		responsavel.put("telefone", telefoneDosDados != null ? telefoneDosDados : doFormulario);
		responsavel.put("telefone_origem",
				telefoneDosDados != null ? "dados_cadastrais" : doFormulario != null && !doFormulario.isBlank() ? "formulario" : null);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("clinica", respostas.get(FormularioDeAtivacao.NOME_DA_CLINICA));
		saida.put("responsavel", responsavel);
		saida.put("formulario_estado", c.formulario().estado().valor());
		saida.put("aprovado_por", c.aprovadoPor());
		return saida;
	}

	private static Map<String, Object> atendimento(AtendimentosDeSuporte.Atendimento a) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", a.id());
		m.put("em", a.em());
		m.put("canal", a.canal());
		m.put("minutos", a.minutos());
		m.put("resumo", a.resumo());
		m.put("membro", a.membro());
		return m;
	}

	/** Os avisos de limite do mês por tipo ({@code {tipo: {total, ultimo_em}}}), como a fotografia os guardou; vazio sem fotografia. */
	private static @Nullable Object avisos(@Nullable ResumoDoCliente resumo) {
		if (resumo == null || resumo.avisosMes() == null) {
			return Map.of();
		}
		JsonNode no = JSON.readTree(resumo.avisosMes());
		return no;
	}
}
