package br.com.orcamentorapido.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.orcamentorapido.core.Avaliacao
import br.com.orcamentorapido.core.Base
import br.com.orcamentorapido.core.CampoRelatorio
import br.com.orcamentorapido.core.ClaudeIa
import br.com.orcamentorapido.core.ClienteIa
import br.com.orcamentorapido.core.Confianca
import br.com.orcamentorapido.core.Correcao
import br.com.orcamentorapido.core.DiferencaCatalogo
import br.com.orcamentorapido.core.ErroIa
import br.com.orcamentorapido.core.Indice
import br.com.orcamentorapido.core.ItemOrcamento
import br.com.orcamentorapido.core.Orcamento
import br.com.orcamentorapido.core.Parte
import br.com.orcamentorapido.core.Produto
import br.com.orcamentorapido.core.Regra
import br.com.orcamentorapido.core.RegraValidada
import br.com.orcamentorapido.core.Sinonimo
import br.com.orcamentorapido.core.SugestaoSinonimo
import br.com.orcamentorapido.core.Tabela
import br.com.orcamentorapido.core.TesteBusca
import br.com.orcamentorapido.core.adicionarRegras
import br.com.orcamentorapido.core.acertos
import br.com.orcamentorapido.core.aprenderComIa
import br.com.orcamentorapido.core.avaliarBusca
import br.com.orcamentorapido.core.catalogoDoRelatorio
import br.com.orcamentorapido.core.compararCatalogos
import br.com.orcamentorapido.core.completarPrecos
import br.com.orcamentorapido.core.correcoes
import br.com.orcamentorapido.core.detectarColunas
import br.com.orcamentorapido.core.excelOrcamento
import br.com.orcamentorapido.core.gerarTermosIa
import br.com.orcamentorapido.core.juntarCatalogo
import br.com.orcamentorapido.core.lerRelatorio
import br.com.orcamentorapido.core.montarOrcamento
import br.com.orcamentorapido.core.regraDeCorrecao
import br.com.orcamentorapido.core.sugerirSinonimos
import br.com.orcamentorapido.core.testesDoHistorico
import br.com.orcamentorapido.core.validarRegras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Catálogo, regras e índice de busca carregados (sempre trocados juntos). */
class Dados(
    val base: Base,
    val indice: Indice,
    val testes: List<TesteBusca>,
    val validacao: List<RegraValidada>,
) {
    val avaliacao: Avaliacao by lazy { avaliarBusca(indice, testes) }
}

data class AnexoUi(val nome: String, val parte: Parte)

data class EstadoOrcamento(
    val texto: String = "",
    val cliente: String = "",
    val anexos: List<AnexoUi> = emptyList(),
    val ocupado: Boolean = false,
    val status: String = "",
    val orcamento: Orcamento? = null,
    val salvo: Boolean = false,
)

data class EstadoConfig(
    val modelo: String,
    val esforco: String,
    val usarIa: Boolean,
    val temChave: Boolean,
)

data class ImportacaoCatalogo(
    val nomeArquivo: String,
    val tabela: Tabela,
    val colunas: Map<CampoRelatorio, String?>,
    val novo: List<Produto>?,
    val diferenca: DiferencaCatalogo?,
    val erro: String?,
)

data class TarefaIa(val rotulo: String, val progresso: Float? = null)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repositorio(app)
    private val config = Configuracoes(app)

    private val _dados = MutableStateFlow<Dados?>(null)
    val dados: StateFlow<Dados?> = _dados.asStateFlow()

    private val _historico = MutableStateFlow<List<Orcamento>>(emptyList())
    val historico: StateFlow<List<Orcamento>> = _historico.asStateFlow()

    private val _orcamento = MutableStateFlow(EstadoOrcamento())
    val orcamento: StateFlow<EstadoOrcamento> = _orcamento.asStateFlow()

    private val _config = MutableStateFlow(lerConfig())
    val configuracao: StateFlow<EstadoConfig> = _config.asStateFlow()

    private val _mensagens = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val mensagens: SharedFlow<String> = _mensagens

    /** Trabalho da IA em andamento fora do orçamento (termos, regras sugeridas...). */
    private val _tarefa = MutableStateFlow<TarefaIa?>(null)
    val tarefa: StateFlow<TarefaIa?> = _tarefa.asStateFlow()

    private val _sugestoesIa = MutableStateFlow<Pair<List<Regra>, List<Sinonimo>>?>(null)
    val sugestoesIa: StateFlow<Pair<List<Regra>, List<Sinonimo>>?> = _sugestoesIa.asStateFlow()

    private val _termosNovos = MutableStateFlow<Map<String, String>?>(null)
    val termosNovos: StateFlow<Map<String, String>?> = _termosNovos.asStateFlow()

    private val _importacao = MutableStateFlow<ImportacaoCatalogo?>(null)
    val importacao: StateFlow<ImportacaoCatalogo?> = _importacao.asStateFlow()

    private val _atualizacao = MutableStateFlow<String?>(null)
    val atualizacao: StateFlow<String?> = _atualizacao.asStateFlow()
    private var linkAtualizacao: String? = null

    private var trabalhoOrcamento: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repo.prepararPrimeiroUso()
            repo.lerRascunho()?.let { r -> _orcamento.update { it.copy(orcamento = r, texto = r.textoPedido, cliente = r.cliente) } }
            recarregarAgora()
            _historico.value = repo.historico()
        }
    }

    private fun avisar(msg: String) { _mensagens.tryEmit(msg) }

    private fun lerConfig() = EstadoConfig(config.modelo, config.esforco, config.usarIa, config.temChave)

    private suspend fun recarregarAgora() = withContext(Dispatchers.Default) {
        val base = repo.carregarBase()
        _dados.value = Dados(base, Indice(base), repo.lerTestes(), validarRegras(base))
    }

    /** Recarrega catálogo/regras depois de salvar algo (em segundo plano). */
    private fun recarregar() { viewModelScope.launch { recarregarAgora() } }

    private fun ia(): ClienteIa? {
        if (!config.usarIa) return null
        val chave = config.chaveApi
        return if (chave.isBlank()) null else ClaudeIa(chave, config.modelo, config.esforco)
    }

    /** Roda [bloco] fora da tela, mostrando erros como mensagem (nada de travar ou fechar o app). */
    private fun emSegundoPlano(bloco: suspend () -> Unit) = viewModelScope.launch {
        try { bloco() } catch (e: ErroIa) { avisar(e.message ?: "Erro na IA.") } catch (e: Exception) { avisar("Erro: ${e.message ?: e.javaClass.simpleName}") }
    }

    // ------------------------------------------------------------------ //
    // Orçamento
    // ------------------------------------------------------------------ //
    fun mudarTexto(texto: String) = _orcamento.update { it.copy(texto = texto) }
    fun mudarCliente(cliente: String) = _orcamento.update { it.copy(cliente = cliente) }

    fun adicionarArquivos(uris: List<Uri>) = emSegundoPlano {
        val novos = withContext(Dispatchers.IO) {
            uris.mapNotNull { uri ->
                runCatching { AnexoUi(Arquivos.nome(getApplication(), uri), Arquivos.parte(getApplication(), uri)) }
                    .onFailure { avisar("Não consegui ler um arquivo: ${it.message}") }.getOrNull()
            }
        }
        _orcamento.update { it.copy(anexos = it.anexos + novos) }
    }

    fun removerAnexo(indice: Int) = _orcamento.update { e -> e.copy(anexos = e.anexos.filterIndexed { i, _ -> i != indice }) }

    /** Conteúdo recebido pelo "Compartilhar" de outro app (WhatsApp, galeria...). */
    fun receberCompartilhado(texto: String?, uris: List<Uri>) {
        if (!texto.isNullOrBlank()) _orcamento.update {
            it.copy(texto = if (it.texto.isBlank()) texto else it.texto.trimEnd() + "\n" + texto)
        }
        if (uris.isNotEmpty()) adicionarArquivos(uris)
    }

    fun montar() {
        val estado = _orcamento.value
        val dados = _dados.value ?: return avisar("Ainda carregando o catálogo...")
        if (estado.texto.isBlank() && estado.anexos.isEmpty()) return avisar("Cole o pedido ou anexe uma foto.")
        val ia = ia()
        if (ia == null && estado.anexos.any { it.parte !is Parte.Texto }) {
            avisar(if (!config.temChave) "Para ler fotos e PDF, coloque a chave da IA em Configurações." else "A IA está desligada em Configurações.")
        }
        trabalhoOrcamento?.cancel()
        trabalhoOrcamento = viewModelScope.launch {
            _orcamento.update { it.copy(ocupado = true, status = "Começando...") }
            try {
                val resultado = withContext(Dispatchers.IO) {
                    montarOrcamento(estado.texto, estado.anexos.map { it.parte }, dados.base, dados.indice, ia,
                        progresso = { msg -> _orcamento.update { it.copy(status = msg) } })
                }.copy(cliente = estado.cliente)
                _orcamento.update { it.copy(orcamento = resultado, salvo = false) }
                withContext(Dispatchers.IO) { repo.salvarRascunho(resultado) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                avisar("Não consegui montar: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _orcamento.update { it.copy(ocupado = false, status = "") }
            }
        }
    }

    fun cancelarMontagem() {
        trabalhoOrcamento?.cancel()
        _orcamento.update { it.copy(ocupado = false, status = "") }
    }

    private fun mudarOrcamento(f: (Orcamento) -> Orcamento) {
        val atual = _orcamento.value.orcamento ?: return
        val novo = f(atual)
        _orcamento.update { it.copy(orcamento = novo, salvo = false) }
        viewModelScope.launch(Dispatchers.IO) { repo.salvarRascunho(novo) }
    }

    /** Troca código/quantidade de um item. O código proposto continua guardado para a IA aprender. */
    fun editarItem(posicao: Int, codigo: String, quantidade: Double, unidade: String) {
        val base = _dados.value?.base ?: return
        mudarOrcamento { o ->
            o.copy(itens = o.itens.mapIndexed { i, item ->
                if (i != posicao) item else {
                    val produto = base.produto(codigo)
                    val mudouCodigo = codigo != item.codigo
                    item.copy(codigo = codigo, quantidade = quantidade, unidade = unidade,
                        descricao = produto?.descricao ?: "", precoMedio = produto?.precoMedio,
                        confianca = if (mudouCodigo && codigo.isNotEmpty()) Confianca.ALTA else item.confianca,
                        conferir = if (mudouCodigo) (if (codigo == item.codigoProposto) "" else "Corrigido por você") else item.conferir)
                }
            })
        }
    }

    fun removerItem(posicao: Int) = mudarOrcamento { o -> o.copy(itens = o.itens.filterIndexed { i, _ -> i != posicao }) }

    fun adicionarItem(pedido: String, codigo: String, quantidade: Double) {
        val base = _dados.value?.base ?: return
        val produto = base.produto(codigo)
        val item = ItemOrcamento(pedido.ifBlank { produto?.descricao ?: codigo }, quantidade, "", codigo,
            produto?.descricao ?: "", Confianca.ALTA, "Incluído por você", produto?.precoMedio, codigoProposto = codigo)
        val atual = _orcamento.value.orcamento
        if (atual == null) {
            val novo = Orcamento(itens = listOf(item), textoPedido = _orcamento.value.texto, cliente = _orcamento.value.cliente)
            _orcamento.update { it.copy(orcamento = novo, salvo = false) }
        } else mudarOrcamento { it.copy(itens = it.itens + item) }
    }

    fun salvarOrcamento() = emSegundoPlano {
        val o = _orcamento.value.orcamento ?: return@emSegundoPlano
        val final = o.copy(cliente = _orcamento.value.cliente, textoPedido = _orcamento.value.texto)
        withContext(Dispatchers.IO) { repo.salvarNoHistorico(final) }
        _orcamento.update { it.copy(orcamento = final, salvo = true) }
        _historico.value = withContext(Dispatchers.IO) { repo.historico() }
        val n = final.itens.count { it.corrigido }
        avisar(if (n > 0) "Salvo. $n correção(ões) para a IA aprender em \"Aprimorar\"." else "Orçamento salvo no histórico.")
    }

    fun novoOrcamento() {
        cancelarMontagem()
        _orcamento.value = EstadoOrcamento()
        viewModelScope.launch(Dispatchers.IO) { repo.salvarRascunho(null) }
    }

    fun abrirDoHistorico(o: Orcamento) {
        val base = _dados.value?.base
        val itens = if (base != null) completarPrecos(o.itens, base) else o.itens
        _orcamento.value = EstadoOrcamento(texto = o.textoPedido, cliente = o.cliente, orcamento = o.copy(itens = itens), salvo = true)
    }

    fun apagarDoHistorico(id: String) = emSegundoPlano {
        withContext(Dispatchers.IO) { repo.apagarDoHistorico(id) }
        _historico.value = withContext(Dispatchers.IO) { repo.historico() }
    }

    fun compartilharExcel() = emSegundoPlano {
        val o = _orcamento.value.orcamento ?: return@emSegundoPlano
        val bytes = withContext(Dispatchers.Default) { excelOrcamento(o) }
        val nome = "orcamento_${o.cliente.ifBlank { o.id }.replace(Regex("[^A-Za-z0-9_-]+"), "_")}.xlsx"
        Arquivos.compartilharArquivo(getApplication(), nome, bytes,
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Enviar Excel do orçamento")
    }

    // ------------------------------------------------------------------ //
    // Regras, sinônimos e testes
    // ------------------------------------------------------------------ //
    fun salvarRegra(posicao: Int?, regra: Regra) = emSegundoPlano {
        val atuais = _dados.value?.base?.regras ?: return@emSegundoPlano
        val novas = if (posicao == null) atuais + regra else atuais.mapIndexed { i, r -> if (i == posicao) regra else r }
        withContext(Dispatchers.IO) { repo.salvarRegras(novas) }
        recarregarAgora()
        avisar("Regra salva.")
    }

    fun apagarRegra(posicao: Int) = emSegundoPlano {
        val atuais = _dados.value?.base?.regras ?: return@emSegundoPlano
        withContext(Dispatchers.IO) { repo.salvarRegras(atuais.filterIndexed { i, _ -> i != posicao }) }
        recarregarAgora()
    }

    fun salvarSinonimo(posicao: Int?, s: Sinonimo) = emSegundoPlano {
        val atuais = _dados.value?.base?.sinonimos ?: return@emSegundoPlano
        val novos = if (posicao == null) atuais + s else atuais.mapIndexed { i, x -> if (i == posicao) s else x }
        withContext(Dispatchers.IO) { repo.salvarSinonimos(novos) }
        recarregarAgora()
        avisar("Sinônimo salvo.")
    }

    fun adicionarSinonimos(lista: List<Sinonimo>) = emSegundoPlano {
        val atuais = _dados.value?.base?.sinonimos ?: return@emSegundoPlano
        withContext(Dispatchers.IO) { repo.salvarSinonimos(atuais + lista) }
        recarregarAgora()
        avisar("${lista.size} sinônimo(s) adicionados.")
    }

    fun apagarSinonimo(posicao: Int) = emSegundoPlano {
        val atuais = _dados.value?.base?.sinonimos ?: return@emSegundoPlano
        withContext(Dispatchers.IO) { repo.salvarSinonimos(atuais.filterIndexed { i, _ -> i != posicao }) }
        recarregarAgora()
    }

    fun sugestoesSinonimos(): List<SugestaoSinonimo> = _dados.value?.base?.let { sugerirSinonimos(it) } ?: emptyList()

    fun adicionarTeste(pedido: String, codigo: String) = emSegundoPlano {
        val dados = _dados.value ?: return@emSegundoPlano
        if (dados.base.produto(codigo) == null) return@emSegundoPlano avisar("Código $codigo não existe no catálogo.")
        withContext(Dispatchers.IO) { repo.salvarTestes(dados.testes + TesteBusca(pedido, codigo, "Manual")) }
        recarregarAgora()
        avisar("Caso de teste guardado.")
    }

    fun apagarTeste(teste: TesteBusca) = emSegundoPlano {
        val dados = _dados.value ?: return@emSegundoPlano
        withContext(Dispatchers.IO) { repo.salvarTestes(dados.testes - teste) }
        recarregarAgora()
    }

    // ------------------------------------------------------------------ //
    // Aprender com as correções
    // ------------------------------------------------------------------ //
    fun correcoesPendentes(): List<Correcao> {
        val regras = _dados.value?.base?.regras ?: emptyList()
        val existentes = regras.map { it.quando.lowercase() to it.lancar }.toSet()
        return correcoes(_historico.value).filter { (it.pedido.lowercase() to it.codigoFinal) !in existentes }
    }

    fun virarRegras(lista: List<Correcao>) = emSegundoPlano {
        val dados = _dados.value ?: return@emSegundoPlano
        val (regras, n) = adicionarRegras(dados.base.regras, lista.map { regraDeCorrecao(it, dados.base) })
        withContext(Dispatchers.IO) { repo.salvarRegras(regras) }
        val novosTestes = testesDoHistorico(lista, emptyList(), dados.testes)
        withContext(Dispatchers.IO) { repo.salvarTestes(dados.testes + novosTestes) }
        recarregarAgora()
        avisar("$n regra(s) nova(s) e ${novosTestes.size} caso(s) de teste.")
    }

    fun virarTestes() = emSegundoPlano {
        val dados = _dados.value ?: return@emSegundoPlano
        val novos = testesDoHistorico(correcoes(_historico.value), acertos(_historico.value), dados.testes)
        withContext(Dispatchers.IO) { repo.salvarTestes(dados.testes + novos) }
        recarregarAgora()
        avisar("${novos.size} caso(s) de teste novos a partir do histórico.")
    }

    fun pedirRegrasIa(lista: List<Correcao>) {
        val ia = ia() ?: return avisar("Coloque a chave da IA em Configurações.")
        val base = _dados.value?.base ?: return
        if (lista.isEmpty()) return avisar("Não há correções para analisar.")
        viewModelScope.launch {
            _tarefa.value = TarefaIa("A IA está analisando as correções...")
            try {
                _sugestoesIa.value = withContext(Dispatchers.IO) { aprenderComIa(lista, base, ia) }
            } catch (e: Exception) {
                avisar(e.message ?: "Erro na IA.")
            } finally { _tarefa.value = null }
        }
    }

    fun aceitarSugestoesIa(regras: List<Regra>, sinonimos: List<Sinonimo>) = emSegundoPlano {
        val base = _dados.value?.base ?: return@emSegundoPlano
        val (todas, n) = adicionarRegras(base.regras, regras)
        withContext(Dispatchers.IO) {
            repo.salvarRegras(todas)
            if (sinonimos.isNotEmpty()) repo.salvarSinonimos(base.sinonimos + sinonimos)
        }
        _sugestoesIa.value = null
        recarregarAgora()
        avisar("$n regra(s) e ${sinonimos.size} sinônimo(s) salvos.")
    }

    fun descartarSugestoesIa() { _sugestoesIa.value = null }

    // ------------------------------------------------------------------ //
    // Termos de busca com IA
    // ------------------------------------------------------------------ //
    fun produtosSemTermos(): List<Produto> {
        val base = _dados.value?.base ?: return emptyList()
        return base.produtos.filter { it.codigo !in base.termosExtra && it.codigo != "0" }
    }

    fun gerarTermos(quantos: Int) {
        val ia = ia() ?: return avisar("Coloque a chave da IA em Configurações.")
        val produtos = produtosSemTermos().take(quantos)
        if (produtos.isEmpty()) return avisar("Todos os produtos já têm termos de busca.")
        viewModelScope.launch {
            _tarefa.value = TarefaIa("Gerando termos de busca...", 0f)
            try {
                _termosNovos.value = withContext(Dispatchers.IO) {
                    gerarTermosIa(produtos, ia) { feitos, total -> _tarefa.value = TarefaIa("Gerando termos: $feitos de $total produtos", feitos.toFloat() / total) }
                }
            } catch (e: Exception) {
                avisar(e.message ?: "Erro na IA.")
            } finally { _tarefa.value = null }
        }
    }

    fun salvarTermos(termos: Map<String, String>) = emSegundoPlano {
        val base = _dados.value?.base ?: return@emSegundoPlano
        withContext(Dispatchers.IO) { repo.salvarTermos(base.termosExtra + termos) }
        _termosNovos.value = null
        recarregarAgora()
        avisar("${termos.size} produto(s) com termos de busca novos.")
    }

    fun descartarTermos() { _termosNovos.value = null }

    fun apagarTermos(codigo: String) = emSegundoPlano {
        val base = _dados.value?.base ?: return@emSegundoPlano
        withContext(Dispatchers.IO) { repo.salvarTermos(base.termosExtra - codigo) }
        recarregarAgora()
    }

    // ------------------------------------------------------------------ //
    // Catálogo a partir do relatório de vendas
    // ------------------------------------------------------------------ //
    fun lerRelatorioDeVendas(uri: Uri) = emSegundoPlano {
        val contexto = getApplication<Application>()
        val nome = Arquivos.nome(contexto, uri)
        val tabela = withContext(Dispatchers.IO) { lerRelatorio(Arquivos.bytes(contexto, uri), nome) }
        if (tabela.colunas.isEmpty()) return@emSegundoPlano avisar("Não encontrei uma tabela nesse arquivo.")
        escolherColunas(nome, tabela, detectarColunas(tabela.colunas))
    }

    fun escolherColunas(nome: String, tabela: Tabela, colunas: Map<CampoRelatorio, String?>) = emSegundoPlano {
        val base = _dados.value?.base
        val resultado = withContext(Dispatchers.Default) {
            runCatching { catalogoDoRelatorio(tabela, colunas) }
        }
        val novo = resultado.getOrNull()
        _importacao.value = ImportacaoCatalogo(nome, tabela, colunas, novo,
            novo?.let { compararCatalogos(base?.produtos ?: emptyList(), it, base?.regras ?: emptyList()) },
            resultado.exceptionOrNull()?.message)
    }

    fun aplicarCatalogo(manterAntigos: Boolean) = emSegundoPlano {
        val imp = _importacao.value ?: return@emSegundoPlano
        val novo = imp.novo ?: return@emSegundoPlano
        val antigo = _dados.value?.base?.produtos ?: emptyList()
        val final = juntarCatalogo(novo, antigo, manterAntigos)
        withContext(Dispatchers.IO) { repo.salvarCatalogo(final) }
        _importacao.value = null
        recarregarAgora()
        avisar("Catálogo atualizado: ${final.size} produtos.")
    }

    fun cancelarImportacao() { _importacao.value = null }

    // ------------------------------------------------------------------ //
    // Configurações, backup e atualização
    // ------------------------------------------------------------------ //
    fun salvarChave(chave: String) {
        config.chaveApi = chave
        _config.value = lerConfig()
        avisar(if (chave.isBlank()) "Chave apagada." else "Chave salva com segurança neste celular.")
    }

    fun mudarModelo(modelo: String) { config.modelo = modelo; _config.value = lerConfig() }
    fun mudarEsforco(esforco: String) { config.esforco = esforco; _config.value = lerConfig() }
    fun mudarUsarIa(usar: Boolean) { config.usarIa = usar; _config.value = lerConfig() }

    fun testarIa() {
        val ia = ia() ?: return avisar("Coloque a chave e ligue a IA primeiro.")
        viewModelScope.launch {
            _tarefa.value = TarefaIa("Testando a conexão com a IA...")
            try {
                val dados = _dados.value ?: return@launch
                val orc = withContext(Dispatchers.IO) { montarOrcamento("1 disjuntor bipolar 20A", base = dados.base, indice = dados.indice, ia = ia) }
                avisar(if (orc.usouIa) "IA funcionando: ${orc.itens.firstOrNull()?.let { "${it.codigo} ${it.descricao}" } ?: "ok"}"
                else orc.avisos.firstOrNull() ?: "A IA não respondeu.")
            } catch (e: Exception) {
                avisar(e.message ?: "Erro na IA.")
            } finally { _tarefa.value = null }
        }
    }

    fun exportarBackup() = emSegundoPlano {
        val bytes = withContext(Dispatchers.IO) { repo.criarBackup() }
        Arquivos.compartilharArquivo(getApplication(), repo.nomeBackup(), bytes, "application/zip", "Guardar backup")
    }

    fun importarArquivoDeDados(uri: Uri) = emSegundoPlano {
        val contexto = getApplication<Application>()
        val importados = withContext(Dispatchers.IO) { repo.importar(Arquivos.bytes(contexto, uri), Arquivos.nome(contexto, uri)) }
        recarregarAgora()
        _historico.value = withContext(Dispatchers.IO) { repo.historico() }
        avisar("Importado: ${importados.count { !it.startsWith("historico/") }} arquivo(s) de dados e ${importados.count { it.startsWith("historico/") }} orçamento(s).")
    }

    fun restaurarPadrao() = emSegundoPlano {
        withContext(Dispatchers.IO) { repo.restaurarPadrao() }
        recarregarAgora()
        avisar("Catálogo, regras e sinônimos voltaram ao padrão do app. O histórico foi mantido.")
    }

    fun exportarCsv(nome: String) = emSegundoPlano {
        val dados = _dados.value ?: return@emSegundoPlano
        val bytes = withContext(Dispatchers.Default) {
            when (nome) {
                Repositorio.REGRAS -> br.com.orcamentorapido.core.Csv.escreverRegras(dados.base.regras)
                Repositorio.SINONIMOS -> br.com.orcamentorapido.core.Csv.escreverSinonimos(dados.base.sinonimos)
                else -> br.com.orcamentorapido.core.Csv.escreverCatalogo(dados.base.produtos, completo = false)
            }
        }
        Arquivos.compartilharArquivo(getApplication(), nome, bytes, "text/csv", "Enviar $nome")
    }

    fun procurarAtualizacao() {
        viewModelScope.launch {
            _atualizacao.value = "Procurando..."
            linkAtualizacao = null
            try {
                val nova = withContext(Dispatchers.IO) { Atualizacao.maisNova() }
                val atual = BuildConfig.VERSION_NAME
                _atualizacao.value = when {
                    nova == null -> "Nenhuma versão publicada ainda."
                    Atualizacao.comparar(nova.nome, atual) > 0 -> { linkAtualizacao = nova.link; "Versão nova: ${nova.nome} (você tem $atual)." }
                    else -> "Você já tem a versão mais nova ($atual)."
                }
            } catch (e: Exception) {
                _atualizacao.value = "Não consegui verificar agora (${e.message})."
            }
        }
    }

    fun baixarAtualizacao() {
        Arquivos.abrirLink(getApplication(), linkAtualizacao ?: Atualizacao.PAGINA)
    }
    val temLinkAtualizacao: Boolean get() = linkAtualizacao != null
}
