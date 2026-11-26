package com.example.mile.presentation

import android.content.res.Resources
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.mile.R
import com.example.mile.databinding.ItemCatalogCarBinding
import com.example.mile.domain.Car
import java.text.NumberFormat
import java.util.Locale

class CarAdapter(private val open: (Car, CatalogPage) -> Unit) :
    ListAdapter<Car, CarAdapter.Holder>(Diff) {

    init {
        stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemCatalogCarBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))

    inner class Holder(private val binding: ItemCatalogCarBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.carBook.setOnClickListener { openCar(CatalogPage.RENTAL) }
            binding.carDetails.setOnClickListener { openCar(CatalogPage.DETAILS) }
        }

        private fun openCar(page: CatalogPage) {
            val position = bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) open(getItem(position), page)
        }

        fun bind(car: Car) = with(binding) {
            val resources = root.resources
            carModel.text = car.model
            carMake.text = car.make
            carRate.text = resources.dailyRate(car)
            carSpecs.text = resources.carSpecs(car)
        }
    }

    private object Diff : DiffUtil.ItemCallback<Car>() {
        override fun areItemsTheSame(oldItem: Car, newItem: Car) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: Car, newItem: Car) = oldItem == newItem
    }
}

fun Resources.dailyRate(car: Car): String = getString(
    R.string.catalog_daily_price,
    NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru-RU")).format(car.dailyRate),
)

fun Resources.carSpecs(car: Car): String = getString(
    R.string.catalog_car_specs,
    car.transmission,
    car.fuel,
    getQuantityString(R.plurals.catalog_car_seats, car.seats, car.seats),
)
