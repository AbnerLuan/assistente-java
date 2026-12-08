package br.com.confirmia.assistente.atendimento.painel;

import java.util.LinkedHashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.retomada.RetomadaParaOCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.equipe.provisionamento.FormularioDeAtivacao;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;
import br.com.confirmia.assistente.cliente.PainelDoCliente;
import br.com.confirmia.assistente.numeros.NumerosDoPerfil;
import jakarta.servlet.http.HttpServletRequest;

/**
 * {@code GET/PUT /api/cliente/atendimento/{numero_id}} (spec P, P2, D6): a configuração estreita da IA que o cliente edita sozinho. Só os campos da D6, gravados pelo mesmo caso de uso
 * da config de hoje ({@link GravacaoDaConfig}), que deixa o resto da config como está. Nenhum dado técnico sai: nem provedor, modelo, comandos, limites, grupo interno nem custo. O número
 * de outro cliente (ou inexistente) é {@code 404}: a busca já corre sob o RLS do cliente do pedido. Com a chave do painel do cliente desligada, 404 antes da permissão.
 */
@RestController
@NoPerfilAtendimento
class AtendimentoDoClienteController {

	private static final String ROTA = "/api/cliente/atendimento/{numero_id}";
	/** O modo "sombra" (a equipe acompanha) não é oferecido ao cliente: ele o vê como "acompanhado" e só a equipe muda. */
	static final String ACOMPANHADO = "acompanhado";

	private final GravacaoDaConfig gravacao;
	private final NumerosDoPerfil doPerfil;
	private final PainelDoCliente painel;
	private final FormularioDeAtivacao formulario;
	private final ExemplosDasSecoes exemplos;
	private final ConfigDoAtendimento configs;
	private final RetomadaParaOCliente retomada;

	AtendimentoDoClienteController(GravacaoDaConfig gravacao, NumerosDoPerfil doPerfil, PainelDoCliente painel, FormularioDeAtivacao formulario,
			ExemplosDasSecoes exemplos, ConfigDoAtendimento configs, RetomadaParaOCliente retomada) {
		this.configs = configs;
		this.retomada = retomada;
		this.gravacao = gravacao;
		this.doPerfil = doPerfil;
		this.painel = painel;
		this.formulario = formulario;
		this.exemplos = exemplos;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_config", nivel = "ver")
	Map<String, Object> obter(@PathVariable("numero_id") String idBruto) {
		exigirPainelDoCliente();
		long id = idDoCaminho(idBruto);
		doPerfil.numeroExistente(id);
		var config = gravacao.saida(id);
		var saida = comRespostasDoCadastro(doCliente(config), config.get("ia_base"));
		// U19c: os exemplos em cinza vêm do modelo do segmento da conta (só na leitura; o PUT e a cópia não os devolvem)
		saida.put("exemplos_das_secoes", exemplos.de(id));
		// Spec X lote 3: o término previsto do acompanhado (só nele) e a retomada em leitura (nula com a função desligada)
		if (ACOMPANHADO.equals(saida.get("como_responde"))) {
			saida.put("acompanhado_ate", configs.acompanhadoAteNoFuso(id, (String) config.get("fuso")));
		}
		saida.put("retomada", retomada.doNumero(id));
		return saida;
	}

	/**
	 * Spec I, I4: as respostas do cadastro de antes (serviços, perguntas e o horário em texto) aparecem nas seções vazias da base, para a pessoa conferir e salvar; nada é gravado na
	 * leitura e o que já está escrito nunca é trocado. {@code base_sugerida} marca a resposta com texto sugerido (a tela mostra "confira e salve"); depois da primeira gravação do cliente nada é sugerido. O horário só entra enquanto não há grade de horários.
	 */
	private Map<String, Object> comRespostasDoCadastro(Map<String, Object> saida, @Nullable Object baseGravada) {
		// Só enquanto a base nunca foi gravada (NULL) ou ainda é a do modelo, com marcador a escrever: salvar a etapa grava texto (mesmo vazio, como espaço), então a seção apagada e salva não volta
		boolean nuncaSalva = baseGravada == null || (baseGravada instanceof String texto && SecoesDaBase.comMarcador(texto));
		var respostas = nuncaSalva ? formulario.ler().respostas() : Map.<String, String>of();
		if (respostas.isEmpty()) {
			return saida;
		}
		boolean haGrade = saida.get("horario") instanceof Map<?, ?> grade
				&& grade.entrySet().stream()
						.anyMatch(e -> !"feriados".equals(e.getKey()) && e.getValue() instanceof java.util.Collection<?> faixas && !faixas.isEmpty());
		String base = textoOuVazio(saida.get("informacoes"));
		String semeada = SecoesDaBase.semear(base, respostas.get(FormularioDeAtivacao.SERVICOS_E_PRECOS),
				respostas.get(FormularioDeAtivacao.PERGUNTAS_FREQUENTES),
				respostas.get(FormularioDeAtivacao.HORARIO), haGrade);
		if (semeada != null && !semeada.equals(base)) {
			saida.put("informacoes", semeada);
			saida.put("base_sugerida", true);
		}
		return saida;
	}

	@PutMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravar(@PathVariable("numero_id") String idBruto, HttpServletRequest requisicao, @RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		exigirPainelDoCliente();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", idBruto, 1, Long.MAX_VALUE);
		var corpo = ModelosDoPainel.lerConfigDoClienteIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();
		doPerfil.numeroExistente(id);
		// O número acompanhado pela equipe (modo sombra) só a equipe muda: o cliente não sai dele pelo como_responde (e a leitura do corpo já recusa colocá-lo nele)
		if (java.util.Objects.requireNonNull(corpo).campos().containsKey("modo") && !sessao.dono() && "sombra".equals(gravacao.saida(id).get("modo"))) {
			throw new ErroHttp(422, "número acompanhado pela equipe: só a equipe muda como a IA responde");
		}
		conferirLimiteDasSecoes(corpo.campos().get("ia_base"));
		// Corpo vazio: nada a gravar (o caso de uso de hoje não aceita um UPDATE sem coluna)
		Map<String, Object> saida;
		try {
			var campos = new java.util.LinkedHashMap<>(java.util.Objects.requireNonNull(corpo).campos());
			// Base apagada pela pessoa: grava um espaço (a IA a lê como vazia), nunca NULL, que quer dizer "nunca gravada" (as respostas do cadastro voltariam)
			if ("".equals(campos.get("ia_base"))) {
				campos.put("ia_base", " ");
			}
			saida = campos.isEmpty() ? gravacao.saida(id) : gravacao.gravar(id, campos);
		}
		catch (ProvedorNaoConfigurado recusa) {
			// O 422 de hoje fala em "nuvem" e "endpoint da empresa": o cliente lê uma frase neutra
			throw new ErroHttp(422, "assistente indisponível; fale com a equipe");
		}
		// A primeira vez que o cliente salva, o passo "revisar as instruções" fica feito (D14)
		painel.instrucoesRevisadas(sessao);
		return doCliente(saida);
	}

	/** U14: as 5.000 letras por seção valem no servidor (antes só a tela conferia); o 422 diz qual seção passou. O total da base segue até 30.000. */
	private static void conferirLimiteDasSecoes(@Nullable Object base) {
		if (!(base instanceof String texto)) {
			return;
		}
		var secao = SecoesDaBase.secaoAcimaDoLimite(texto);
		if (secao != null) {
			String doTexto = SecoesDaBase.ler(texto).getOrDefault(secao, "");
			int tem = doTexto.codePointCount(0, doTexto.length());
			var br = java.util.Locale.of("pt", "BR");
			throw new ErroHttp(422, String.format(br, "A seção \"%s\" passa de %,d caracteres (tem %,d). Reduza o texto ou passe parte dele para outra seção.",
					secao.titulo(), SecoesDaBase.LIMITE_DA_SECAO, tem));
		}
	}

	/**
	 * {@code POST /api/cliente/atendimento/{numero_id}/copiar-de/{origem_id}} (spec O, O7, CAO7.2): "Copiar a configuração de outro número". Passa para o número a configuração
	 * estreita do outro (os campos da D6: instruções, base, horário, fuso, mensagem ao passar e o aviso de sem resposta, e como a IA responde, menos quando um dos dois está
	 * acompanhado pela equipe). Os dois números são do cliente do pedido: o de outro cliente (ou inexistente) é {@code 404}, sob o RLS. O resto da config (técnica) não muda.
	 */
	@PostMapping(ROTA + "/copiar-de/{origem_id}")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_config", nivel = "editar")
	Map<String, Object> copiar(@PathVariable("numero_id") String destinoBruto, @PathVariable("origem_id") String origemBruto,
			@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		exigirPainelDoCliente();
		var erros = new Erros();
		Long destino = Pydantic.inteiroDoCaminho(erros, "numero_id", destinoBruto, 1, Long.MAX_VALUE);
		Long origem = Pydantic.inteiroDoCaminho(erros, "origem_id", origemBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		doPerfil.numeroExistente(destino);
		doPerfil.numeroExistente(origem);
		if (destino.equals(origem)) {
			throw new ErroHttp(422, "escolha outro número para copiar a configuração");
		}
		var deOrigem = gravacao.saida(origem);
		var campos = new LinkedHashMap<String, Object>();
		campos.put("ia_instrucoes", deOrigem.get("ia_instrucoes"));
		campos.put("ia_base", deOrigem.get("ia_base"));
		for (String coluna : java.util.List.of("fuso", "mensagem_transferencia", "alerta_sem_resposta_min")) {
			if (deOrigem.get(coluna) != null) {
				campos.put(coluna, deOrigem.get(coluna));
			}
		}
		Object grade = horario(deOrigem.get("horario_json"));
		if (grade != null) {
			campos.put("horario_json", grade);
		}
		// O número acompanhado pela equipe (sombra) só a equipe muda, e nunca se copia a sombra: o modo só vai entre números sem acompanhamento
		var modoDeOrigem = deOrigem.get("modo");
		if (modoDeOrigem != null && !"sombra".equals(modoDeOrigem) && !"sombra".equals(gravacao.saida(destino).get("modo"))) {
			campos.put("modo", modoDeOrigem);
		}
		Map<String, Object> saida;
		try {
			saida = gravacao.gravar(destino, campos);
		}
		catch (ProvedorNaoConfigurado recusa) {
			throw new ErroHttp(422, "assistente indisponível; fale com a equipe");
		}
		painel.instrucoesRevisadas(sessao);
		return doCliente(saida);
	}

	/** O cliente da instalação (a operação) e a chave desligada ficam em {@code operacao} (D3): estas rotas não existem para eles. */
	private void exigirPainelDoCliente() {
		if (!painel.modoCliente()) {
			throw new ErroHttp(404, "Not Found");
		}
	}

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "numero_id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return id;
	}

	/** A config de hoje vista pelo cliente: só os campos da D6, com os nomes dele e a sombra como "acompanhado". */
	static Map<String, Object> doCliente(Map<String, Object> config) {
		var saida = new LinkedHashMap<String, Object>();
		String modo = (String) config.get("modo");
		saida.put("como_responde", "sombra".equals(modo) ? ACOMPANHADO : modo);
		saida.put("instrucoes", textoOuVazio(config.get("ia_instrucoes")));
		// o espaço que marca "base apagada e salva" volta como vazio
		String base = textoOuVazio(config.get("ia_base"));
		saida.put("informacoes", base.isBlank() ? "" : base);
		saida.put("horario", horario(config.get("horario_json")));
		saida.put("fuso", config.get("fuso"));
		saida.put("mensagem_ao_passar", config.get("mensagem_transferencia"));
		saida.put("avisar_sem_resposta_min", config.get("alerta_sem_resposta_min"));
		return saida;
	}

	private static String textoOuVazio(@Nullable Object valor) {
		return valor instanceof String texto ? texto : "";
	}

	/** O horário como objeto (a coluna guarda o texto do JSON); vazio ou ilegível vira {@code null}: a tela pede para configurar. */
	private static @Nullable Object horario(@Nullable Object bruto) {
		if (!(bruto instanceof String texto) || texto.isBlank()) {
			return null;
		}
		try {
			return JsonDoPythonLido.ler(texto);
		}
		catch (JsonDoPythonLido.JsonInvalido ilegivel) {
			return null;
		}
	}
}
